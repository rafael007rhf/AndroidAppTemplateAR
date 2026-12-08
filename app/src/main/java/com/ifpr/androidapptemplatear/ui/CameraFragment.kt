package com.ifpr.androidapptemplatear.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.util.Log
import android.view.MotionEvent
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.repeatOnLifecycle
import com.ifpr.androidapptemplatear.databinding.FragmentCameraBinding
import io.github.sceneview.math.Rotation
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import com.ifpr.androidapptemplatear.R
import io.github.sceneview.SceneView
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.ar.node.AnchorNode
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CameraFragment : Fragment() {

    private enum class Mode {
        CHECKING,
        AR,
        CAMERA,
        STATIC
    }

    companion object {
        private const val AVAILABILITY_TIMEOUT_MS = 4000L
        private const val AR_TIMEOUT_MS = 15000L
        private const val CAMERA_TIMEOUT_MS = 8000L
    }

    private var mode = Mode.CHECKING

    private var container: FrameLayout? = null
    private var binding: FragmentCameraBinding? = null
    private val game: GameViewModel by activityViewModels()
    private var currentCrystal: Crystal? = null
    private var modelFailed = false
    private var simulatedPosition = 0f
    private var placed = false
    private var yaw = 0f
    private var lastTouchX = 0f
    private var music: MediaPlayer? = null
    private var effects: SoundPool? = null
    private val collectionSounds = mutableMapOf<Crystal, Int>()
    private val hideFeedback = Runnable { binding?.feedback?.isVisible = false }

    private var sceneView: SceneView? = null
    private var arView: ARSceneView? = null

    private var modelNode: ModelNode? = null
    private var anchorNode: AnchorNode? = null
    private var placementHit: HitResult? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraPreview: Preview? = null

    private var loadJob: Job? = null
    private var availabilityJob: Job? = null
    private var arWatchdogJob: Job? = null
    private var cameraWatchdogJob: Job? = null

    private var generation = 0
    private var modelGeneration = 0
    private var pendingAr = false

    private var arTracking = false
    private var cameraStreaming = false

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (container != null) {
                when {
                    !granted -> startPreview(useCamera = false)
                    pendingAr -> startAr()
                    else -> startPreview(useCamera = true)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        parent: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(
            R.layout.fragment_camera,
            parent,
            false
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ui = FragmentCameraBinding.bind(view)
        binding = ui
        container = ui.sceneContainer
        ui.place.setOnClickListener { placeCrystal() }
        ui.collect.setOnClickListener { collectCrystal() }
        ui.move.setOnClickListener {
            if ((mode == Mode.CAMERA || mode == Mode.STATIC) &&
                currentCrystal != null && !placed && game.canPlay()) {
                simulatedPosition += 0.25f
                game.movement.updatePosition(0f, simulatedPosition)
                renderControls()
            }
        }
        loadCollectionSounds()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                game.state.collect { state ->
                    ui.score.text = getString(R.string.score, state.score)
                    ui.timer.text = getString(R.string.timer, state.secondsLeft)
                    ui.timer.setBackgroundResource(
                        if (state.secondsLeft <= 5) R.drawable.hud_urgent else R.drawable.hud_panel
                    )
                    val crystal = state.crystal.takeUnless { state.isOver }
                    if (currentCrystal != crystal) {
                        currentCrystal = crystal
                        loadModel()
                    }
                    renderControls()
                }
            }
        }
        checkAvailability()
        renderControls()
    }

    /**
     * Identificação por características comuns de emuladores.
     * Por escolha deste aplicativo, eles iniciam sem ARCore.
     */
    private fun isEmulator(): Boolean {
        return Build.FINGERPRINT.startsWith("generic") ||
                Build.FINGERPRINT.startsWith("unknown") ||
                Build.MODEL.contains("google_sdk", ignoreCase = true) ||
                Build.MODEL.contains("Emulator", ignoreCase = true) ||
                Build.MODEL.contains(
                    "Android SDK built for",
                    ignoreCase = true
                ) ||
                Build.PRODUCT.contains("sdk", ignoreCase = true) ||
                Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
                Build.HARDWARE.contains("ranchu", ignoreCase = true)
    }

    private fun checkAvailability() {
        availabilityJob?.cancel()

        // Não tenta iniciar ARCore no emulador.
        if (isEmulator()) {
            requestMode(useAr = false)
            return
        }

        val expected = generation
        var resolved = false

        availabilityJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(AVAILABILITY_TIMEOUT_MS)

            if (
                !resolved &&
                container != null &&
                expected == generation
            ) {
                resolved = true
                requestMode(useAr = false)
            }
        }

        try {
            ArCoreApk.getInstance()
                .checkAvailabilityAsync(requireContext()) { availability ->
                    activity?.runOnUiThread {
                        if (
                            !resolved &&
                            container != null &&
                            expected == generation
                        ) {
                            resolved = true
                            availabilityJob?.cancel()
                            availabilityJob = null

                            val installed =
                                availability ==
                                        ArCoreApk.Availability.SUPPORTED_INSTALLED

                            requestMode(useAr = installed)
                        }
                    }
                }
        } catch (_: Exception) {
            if (
                !resolved &&
                container != null &&
                expected == generation
            ) {
                resolved = true
                availabilityJob?.cancel()
                availabilityJob = null

                requestMode(useAr = false)
            }
        }
    }

    private fun requestMode(useAr: Boolean) {
        pendingAr = useAr

        val permitted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        when {
            !permitted -> {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }

            useAr -> startAr()

            else -> startPreview(useCamera = true)
        }
    }

    private fun startAr() {
        val host = container ?: return

        clearScene()
        mode = Mode.AR

        val expected = generation

        renderControls()

        try {
            val ar = ARSceneView(requireContext())

            arView = ar
            sceneView = ar

            ar.configureSession { _, config ->
                config.planeFindingMode =
                    Config.PlaneFindingMode.HORIZONTAL

                config.lightEstimationMode =
                    Config.LightEstimationMode.DISABLED
            }

            ar.onSessionFailed = {
                host.post {
                    if (
                        container != null &&
                        expected == generation &&
                        mode == Mode.AR
                    ) {
                        startPreview(useCamera = true)
                    }
                }
            }

            ar.onSessionUpdated = { _, frame ->
                if (
                    expected == generation &&
                    mode == Mode.AR
                ) {
                    arTracking = frame.camera.trackingState == TrackingState.TRACKING
                    if (arTracking) {
                        val pose = frame.camera.pose
                        game.movement.updatePosition(pose.tx(), pose.tz())
                    } else {
                        game.movement.clearTracking()
                    }
                    if (!placed) {
                        placementHit = if (arTracking && ar.width > 0 && ar.height > 0) {
                            frame.hitTest(ar.width / 2f, ar.height * 0.70f).firstOrNull { hit ->
                                val plane = hit.trackable as? Plane
                                plane != null && plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                                    plane.trackingState == TrackingState.TRACKING &&
                                    plane.isPoseInPolygon(hit.hitPose)
                            }
                        } else null
                    }
                    renderControls()
                }
            }

            ar.lifecycle = viewLifecycleOwner.lifecycle
            ar.setOnTouchListener { _, event -> rotateCrystal(event) }

            host.addView(ar, fullSize())

            startArWatchdog(expected)
            loadModel()

        } catch (_: Exception) {
            startPreview(useCamera = true)
        }
    }

    /**
     * Troca automaticamente quando o ARCore não consegue rastrear.
     * Conta somente o tempo em que a tela está em primeiro plano.
     * A ausência de uma superfície, sozinha, não provoca a troca.
     */
    private fun startArWatchdog(expected: Int) {
        arWatchdogJob?.cancel()

        arWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutTrackingMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)

                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.AR
                ) {
                    return@launch
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle
                    .currentState.isAtLeast(Lifecycle.State.RESUMED)

                if (!resumed || arTracking) {
                    withoutTrackingMs = 0L
                } else {
                    withoutTrackingMs += elapsed
                }

                if (withoutTrackingMs >= AR_TIMEOUT_MS) {
                    startPreview(useCamera = true)
                    return@launch
                }
            }
        }
    }

    private fun startPreview(useCamera: Boolean) {
        val host = container ?: return

        clearScene()

        mode = if (useCamera) Mode.CAMERA else Mode.STATIC

        simulatedPosition = 0f
        game.movement.updatePosition(0f, simulatedPosition)
        renderControls()

        host.setBackgroundColor(Color.rgb(45, 55, 65))

        val cameraView = if (useCamera) {
            PreviewView(requireContext()).apply {
                implementationMode =
                    PreviewView.ImplementationMode.COMPATIBLE

                scaleType = PreviewView.ScaleType.FILL_CENTER

                host.addView(this, fullSize())
            }
        } else {
            null
        }

        try {
            val scene = SceneView(
                context = requireContext(),
                isOpaque = !useCamera
            )

            scene.lifecycle = viewLifecycleOwner.lifecycle
            scene.setOnTouchListener { _, event -> rotateCrystal(event) }
            scene.cameraNode.position = Position(0f, 0f, 3f)
            scene.cameraNode.lookAt(Position(0f, 0f, 0f))

            sceneView = scene

            host.addView(scene, fullSize())

            loadModel()

            if (cameraView != null) {
                openCamera(cameraView)
            }
        } catch (_: Exception) {
            Log.w("CrystalCamera", "Could not start preview scene")
            modelFailed = true
            renderControls()
        }
    }

    private fun openCamera(previewView: PreviewView) {
        val context = context ?: return

        val expected = generation
        val owner = viewLifecycleOwner

        // O prazo também cobre a obtenção do CameraProvider.
        startCameraWatchdog(expected)

        try {
            val future = ProcessCameraProvider.getInstance(context)

            future.addListener({
                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.CAMERA
                ) {
                    return@addListener
                }

                try {
                    val provider = future.get()

                    val selector = when {
                        provider.hasCamera(
                            CameraSelector.DEFAULT_BACK_CAMERA
                        ) -> CameraSelector.DEFAULT_BACK_CAMERA

                        provider.hasCamera(
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        ) -> CameraSelector.DEFAULT_FRONT_CAMERA

                        else -> {
                            startPreview(useCamera = false)
                            return@addListener
                        }
                    }

                    val preview = Preview.Builder().build()

                    preview.setSurfaceProvider(
                        previewView.surfaceProvider
                    )

                    cameraProvider = provider
                    cameraPreview = preview

                    previewView.previewStreamState.observe(owner) { state ->
                        if (
                            expected == generation &&
                            mode == Mode.CAMERA
                        ) {
                            cameraStreaming =
                                state == PreviewView.StreamState.STREAMING
                        }
                    }

                    provider.bindToLifecycle(
                        owner,
                        selector,
                        preview
                    )

                } catch (_: Exception) {
                    if (
                        expected == generation &&
                        container != null
                    ) {
                        startPreview(useCamera = false)
                    }
                }
            }, ContextCompat.getMainExecutor(context))

        } catch (_: Exception) {
            if (
                expected == generation &&
                container != null
            ) {
                startPreview(useCamera = false)
            }
        }
    }

    private fun startCameraWatchdog(expected: Int) {
        cameraWatchdogJob?.cancel()

        cameraWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            var withoutCameraMs = 0L
            var lastTime = SystemClock.elapsedRealtime()

            while (isActive) {
                delay(500L)

                if (
                    container == null ||
                    expected != generation ||
                    mode != Mode.CAMERA
                ) {
                    return@launch
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastTime
                lastTime = now

                val resumed = viewLifecycleOwner.lifecycle
                    .currentState.isAtLeast(Lifecycle.State.RESUMED)

                if (!resumed || cameraStreaming) {
                    withoutCameraMs = 0L
                } else {
                    withoutCameraMs += elapsed
                }

                if (withoutCameraMs >= CAMERA_TIMEOUT_MS) {
                    startPreview(useCamera = false)
                    return@launch
                }
            }
        }
    }

    private fun loadModel() {
        loadJob?.cancel()
        modelGeneration++
        removeModel()
        modelFailed = false
        val scene = sceneView ?: run { renderControls(); return }
        val crystal = currentCrystal ?: run { renderControls(); return }
        val expected = generation
        val expectedModel = modelGeneration
        val isAr = mode == Mode.AR
        renderControls()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val instance = scene.modelLoader.loadModelInstance(crystal.asset)
                if (expected != generation || expectedModel != modelGeneration || sceneView !== scene) {
                    return@launch
                }
                if (instance == null) {
                    modelFailed = true
                    renderControls()
                    return@launch
                }
                modelNode = ModelNode(
                    modelInstance = instance,
                    scaleToUnits = if (isAr) 0.28f else 1.5f,
                    centerOrigin = Position(0f, -1f, 0f)
                ).apply { isEditable = false }
                renderControls()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (expected == generation && expectedModel == modelGeneration) {
                    Log.w("CrystalCamera", "Could not load crystal", e)
                    modelFailed = true
                    renderControls()
                }
            }
        }
    }

    private fun canPlace(): Boolean {
        val ready = when (mode) {
            Mode.AR -> arTracking && placementHit != null
            Mode.CAMERA, Mode.STATIC -> sceneView != null
            Mode.CHECKING -> false
        }
        return ready && game.movement.canPlace && !placed &&
            modelNode != null && currentCrystal != null && game.canPlay()
    }

    private fun placeCrystal() {
        if (!canPlace()) return
        val model = modelNode ?: return
        try {
            if (mode == Mode.AR) {
                val ar = arView ?: return
                val hit = placementHit ?: return
                val anchor = AnchorNode(engine = ar.engine, anchor = hit.createAnchor())
                anchorNode = anchor
                anchor.addChildNode(model)
                ar.addChildNode(anchor)
                placementHit = null
            } else {
                val scene = sceneView ?: return
                scene.addChildNode(model)
            }
            placed = true
            game.recordPlacement()
        } catch (e: Exception) {
            Log.w("CrystalCamera", "Could not place crystal", e)
            loadModel()
        }
        renderControls()
    }

    private fun collectCrystal() {
        val ui = binding ?: return
        val crystal = currentCrystal ?: return
        if (!placed || !game.canPlay()) return
        val points = game.collect()
        if (points <= 0) return
        loadModel()
        collectionSounds[crystal]?.let { effects?.play(it, 0.85f, 0.85f, 1, 0, 1f) }
        ui.feedback.text = getString(R.string.points_gained, points)
        ui.feedback.isVisible = true
        ui.feedback.removeCallbacks(hideFeedback)
        ui.feedback.postDelayed(hideFeedback, 1800)
        renderControls()
    }

    private fun rotateCrystal(event: MotionEvent): Boolean {
        val model = modelNode?.takeIf { placed && game.canPlay() } ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> lastTouchX = event.x
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1) {
                    val delta = (event.x - lastTouchX) / resources.displayMetrics.density
                    yaw = (yaw + delta * 1.4f) % 360f
                    model.rotation = Rotation(0f, yaw, 0f)
                }
                lastTouchX = event.x
            }
            MotionEvent.ACTION_POINTER_UP ->
                lastTouchX = event.getX(if (event.actionIndex == 0) 1 else 0)
        }
        return true
    }

    private fun renderControls() {
        val ui = binding ?: return
        val state = game.state.value
        val simulated = mode == Mode.CAMERA || mode == Mode.STATIC
        val active = currentCrystal != null && !state.isOver && game.canPlay()
        ui.place.isEnabled = canPlace()
        ui.collect.isEnabled = placed && active
        ui.move.isVisible = simulated && active && !placed && game.movement.requiresMovement
        ui.move.isEnabled = ui.move.isVisible && !game.movement.canPlace
        ui.modeLabel.isVisible = simulated
        if (simulated) ui.modeLabel.setText(
            if (mode == Mode.CAMERA) R.string.simulation_camera else R.string.simulation_static
        )
        ui.reticle.isVisible = active && !placed && !modelFailed && mode != Mode.CHECKING
        val message = when {
            state.isOver -> getString(R.string.round_finished)
            mode == Mode.CHECKING -> getString(R.string.preparing_scene)
            currentCrystal == null -> getString(R.string.select_to_start)
            modelFailed -> getString(R.string.crystal_load_failed)
            placed -> getString(R.string.crystal_placed)
            game.movement.requiresMovement && !game.movement.canPlace && (simulated || arTracking) -> {
                val cm = kotlin.math.ceil(game.movement.remainingMeters * 100f).toInt()
                getString(if (simulated) R.string.simulation_walk else R.string.walk_instruction, cm)
            }
            modelNode == null -> getString(R.string.preparing_crystal)
            simulated -> getString(R.string.simulation_place)
            canPlace() -> getString(R.string.place_instruction)
            else -> getString(R.string.scan_surface)
        }
        if (ui.instructions.text.toString() != message) ui.instructions.text = message
    }

    private fun removeModel() {
        val scene = sceneView
        modelNode?.let { model ->
            runCatching {
                if (anchorNode != null) anchorNode?.removeChildNode(model)
                else if (placed) scene?.removeChildNode(model)
            }
            runCatching { model.destroy() }
        }
        modelNode = null
        anchorNode?.let { anchor ->
            runCatching { scene?.removeChildNode(anchor) }
            runCatching { anchor.anchor.detach() }
            runCatching { anchor.destroy() }
        }
        anchorNode = null
        placementHit = null
        placed = false
        yaw = 0f
    }

    private fun loadCollectionSounds() {
        val pool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        effects = pool
        collectionSounds[Crystal.BLUE] = pool.load(requireContext(), R.raw.coleta_azul, 1)
        collectionSounds[Crystal.GREEN] = pool.load(requireContext(), R.raw.coleta_verde, 1)
        collectionSounds[Crystal.PURPLE] = pool.load(requireContext(), R.raw.coleta_roxo, 1)
    }

    override fun onResume() {
        super.onResume()
        effects?.autoResume()
        music = MediaPlayer.create(requireContext(), R.raw.ambiente)?.apply {
            isLooping = true
            setVolume(0.25f, 0.25f)
            start()
        }
    }

    override fun onPause() {
        if (mode == Mode.AR) {
            arTracking = false
            placementHit = null
            game.movement.newCoordinateSpace()
        }
        effects?.autoPause()
        music?.release()
        music = null
        super.onPause()
    }

    private fun clearScene() {
        generation++
        modelGeneration++

        arWatchdogJob?.cancel()
        arWatchdogJob = null

        cameraWatchdogJob?.cancel()
        cameraWatchdogJob = null

        loadJob?.cancel()
        loadJob = null

        cameraPreview?.let { preview ->
            runCatching {
                cameraProvider?.unbind(preview)
            }
        }

        cameraPreview = null
        cameraProvider = null

        arTracking = false
        cameraStreaming = false
        game.movement.newCoordinateSpace()

        removeModel()

        sceneView?.let { scene ->
            runCatching {
                scene.lifecycle = null
                scene.destroy()
            }
        }

        sceneView = null
        arView = null

        container?.removeAllViews()
    }

    private fun fullSize() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    override fun onDestroyView() {
        availabilityJob?.cancel()
        availabilityJob = null

        clearScene()

        binding?.feedback?.removeCallbacks(hideFeedback)
        effects?.release()
        effects = null
        collectionSounds.clear()
        binding = null
        container = null
        currentCrystal = null

        pendingAr = false
        mode = Mode.CHECKING

        super.onDestroyView()
    }
}
