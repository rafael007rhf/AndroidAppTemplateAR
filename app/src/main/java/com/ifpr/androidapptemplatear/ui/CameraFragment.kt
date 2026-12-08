package com.ifpr.androidapptemplatear.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import com.ifpr.androidapptemplatear.R
import io.github.sceneview.SceneView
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
        CAMERA,
        STATIC,
        ERROR
    }

    companion object {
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

    private var modelNode: ModelNode? = null

    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraPreview: Preview? = null

    private var loadJob: Job? = null
    private var cameraWatchdogJob: Job? = null

    private var generation = 0
    private var modelGeneration = 0
    private var permissionPending = false
    private var previewErrorMessage = R.string.camera_unavailable
    private var sensorManager: SensorManager? = null
    private var stepSensor: Sensor? = null
    private var stepPermissionPending = false
    private var stepPermissionAsked = false
    private var sensorReady = false
    private var physicalPosition = 0f
    private var counterBaseline: Int? = null
    private var acceptStepsAfter = Long.MAX_VALUE
    private val accelerometerSteps = AccelerationStepDetector()
    private var cameraStreaming = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionPending = false
            if (container != null) {
                if (granted || isEmulator()) startPreview(useCamera = granted)
                else showPreviewError(R.string.camera_permission)
            }
        }

    private val stepPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            stepPermissionPending = false
            if (binding != null && isResumed) startStepSensor()
            renderControls()
        }

    private val stepListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        override fun onSensorChanged(event: SensorEvent) {
            if (isEmulator() || !isResumed || !sensorReady || binding == null) return
            val count = when (event.sensor.type) {
                Sensor.TYPE_STEP_DETECTOR -> if (event.values[0] >= 1f) 1 else 0
                Sensor.TYPE_STEP_COUNTER -> {
                    val current = event.values[0].toInt()
                    val previous = counterBaseline
                    counterBaseline = current
                    if (previous == null || current < previous) 0 else current - previous
                }
                Sensor.TYPE_ACCELEROMETER -> if (accelerometerSteps.onSample(
                    event.values[0], event.values[1], event.values[2], event.timestamp
                )) 1 else 0
                else -> 0
            }
            if (count > 0 && event.timestamp > acceptStepsAfter && !placed &&
                game.movement.requiresMovement && !game.movement.canPlace && game.canPlay()) {
                physicalPosition += count.coerceAtMost(2) * 0.5f
                game.movement.updatePosition(0f, physicalPosition)
                renderControls()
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
        ui.place.setOnClickListener {
            if (mode == Mode.ERROR) {
                mode = Mode.CHECKING
                requestCamera()
            } else if (!isEmulator() && !sensorReady) {
                stepPermissionAsked = false
                startStepSensor()
                renderControls()
            } else {
                placeCrystal()
            }
        }
        ui.collect.setOnClickListener { collectCrystal() }
        ui.move.setOnClickListener {
            if (isEmulator() && (mode == Mode.CAMERA || mode == Mode.STATIC) &&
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
        requestCamera()
        renderControls()
    }

    /**
     * Identificação por características comuns de emuladores.
     * Por escolha deste aplicativo, eles iniciam sem ARCore.
     */
    private fun isEmulator(): Boolean {
        // Do not treat a generic/unknown fingerprint alone as an emulator:
        // real phones with custom Android builds can report those values.
        return Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
            Build.HARDWARE.contains("ranchu", ignoreCase = true) ||
            Build.MODEL.equals("google_sdk", ignoreCase = true) ||
            Build.MODEL.startsWith("Android SDK built for", ignoreCase = true) ||
            (Build.FINGERPRINT.startsWith("generic") &&
                (Build.PRODUCT.startsWith("sdk") || Build.MODEL.contains("Emulator", true)))
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestCamera() {
        if (container == null || permissionPending) return
        if (hasCameraPermission()) startPreview(useCamera = true)
        else {
            permissionPending = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun hasStepPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED

    private fun startStepSensor() {
        if (isEmulator() || binding == null || !isResumed || mode != Mode.CAMERA) return
        if (!hasStepPermission()) {
            if (!stepPermissionPending && !stepPermissionAsked) {
                stepPermissionAsked = true
                stepPermissionPending = true
                stepPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
            return
        }
        if (sensorReady) return
        val manager = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager = manager
        counterBaseline = null
        accelerometerSteps.reset()
        for (type in intArrayOf(Sensor.TYPE_STEP_DETECTOR, Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_ACCELEROMETER)) {
            val sensor = manager.getDefaultSensor(type) ?: continue
            val registered = runCatching {
                manager.registerListener(stepListener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            if (registered) {
                stepSensor = sensor
                sensorReady = true
                acceptStepsAfter = SystemClock.elapsedRealtimeNanos()
                break
            }
        }
        renderControls()
    }

    private fun stopStepSensor() {
        sensorManager?.unregisterListener(stepListener)
        sensorManager = null
        stepSensor = null
        sensorReady = false
        counterBaseline = null
        accelerometerSteps.reset()
        acceptStepsAfter = Long.MAX_VALUE
    }

    private fun showPreviewError(message: Int) {
        if (container == null) return
        clearScene()
        mode = Mode.ERROR
        previewErrorMessage = message
        renderControls()
    }

    private fun startPreview(useCamera: Boolean) {
        if (!useCamera && !isEmulator()) {
            showPreviewError(R.string.camera_unavailable)
            return
        }
        val host = container ?: return

        clearScene()

        mode = if (useCamera) Mode.CAMERA else Mode.STATIC

        simulatedPosition = 0f
        physicalPosition = 0f
        game.movement.updatePosition(0f, 0f)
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
                startStepSensor()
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
                            renderControls()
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
                    scaleToUnits = 1.5f,
                    centerOrigin = Position(0f, 0f, 0f)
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
            Mode.CAMERA -> sceneView != null && (isEmulator() || (cameraStreaming && sensorReady))
            Mode.STATIC -> isEmulator() && sceneView != null
            Mode.CHECKING, Mode.ERROR -> false
        }
        return ready && game.movement.canPlace && !placed &&
            modelNode != null && currentCrystal != null && game.canPlay()
    }

    private fun placeCrystal() {
        if (!canPlace()) return
        val model = modelNode ?: return
        try {
            val scene = sceneView ?: return
            scene.addChildNode(model)
            placed = true
            game.recordPlacement()
            acceptStepsAfter = Long.MAX_VALUE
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
        acceptStepsAfter = SystemClock.elapsedRealtimeNanos()
        counterBaseline = null
        accelerometerSteps.reset()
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
        val simulated = isEmulator() && (mode == Mode.CAMERA || mode == Mode.STATIC)
        val active = currentCrystal != null && !state.isOver && game.canPlay()
        val needsPermission = !isEmulator() && mode == Mode.CAMERA && !sensorReady && !hasStepPermission()
        ui.place.setText(when {
            mode == Mode.ERROR -> R.string.retry_camera
            needsPermission -> R.string.allow_steps
            else -> R.string.place
        })
        ui.place.isEnabled = mode == Mode.ERROR || (needsPermission && !stepPermissionPending) || canPlace()
        ui.collect.isEnabled = placed && active
        ui.move.isVisible = simulated && active && !placed && game.movement.requiresMovement
        ui.move.isEnabled = ui.move.isVisible && !game.movement.canPlace
        ui.modeLabel.isVisible = simulated || mode == Mode.CAMERA
        if (ui.modeLabel.isVisible) ui.modeLabel.setText(
            if (simulated) {
                if (mode == Mode.CAMERA) R.string.simulation_camera else R.string.simulation_static
            } else if (stepSensor?.type == Sensor.TYPE_ACCELEROMETER) {
                R.string.phone_acceleration
            } else R.string.phone_steps
        )
        ui.reticle.isVisible = active && !placed && !modelFailed &&
            (mode == Mode.CAMERA || simulated)
        val message = when {
            mode == Mode.ERROR -> getString(previewErrorMessage)
            mode == Mode.CHECKING -> getString(R.string.preparing_scene)
            state.isOver -> getString(R.string.round_finished)
            needsPermission -> getString(R.string.steps_permission)
            !isEmulator() && mode == Mode.CAMERA && !sensorReady -> getString(R.string.steps_unavailable)
            !isEmulator() && mode == Mode.CAMERA && !cameraStreaming -> getString(R.string.preparing_camera)
            currentCrystal == null -> getString(R.string.select_to_start)
            modelFailed -> getString(R.string.crystal_load_failed)
            placed -> getString(R.string.crystal_placed)
            game.movement.requiresMovement && !game.movement.canPlace -> {
                val cm = kotlin.math.ceil(game.movement.remainingMeters * 100f).toInt()
                if (simulated) getString(R.string.simulation_walk, cm)
                else getString(R.string.phone_walk, kotlin.math.ceil(cm / 50.0).toInt())
            }
            modelNode == null -> getString(R.string.preparing_crystal)
            simulated -> getString(R.string.simulation_place)
            else -> getString(R.string.phone_place)
        }
        if (ui.instructions.text.toString() != message) ui.instructions.text = message
    }

    private fun removeModel() {
        val scene = sceneView
        modelNode?.let { model ->
            if (placed) runCatching { scene?.removeChildNode(model) }
            runCatching { model.destroy() }
        }
        modelNode = null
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
        binding?.root?.post { startStepSensor() }
        effects?.autoResume()
        music = MediaPlayer.create(requireContext(), R.raw.ambiente)?.apply {
            isLooping = true
            setVolume(0.25f, 0.25f)
            start()
        }
    }

    override fun onPause() {
        stopStepSensor()
        effects?.autoPause()
        music?.release()
        music = null
        super.onPause()
    }

    private fun clearScene() {
        generation++
        modelGeneration++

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

        stopStepSensor()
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

        container?.removeAllViews()
    }

    private fun fullSize() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )

    override fun onDestroyView() {
        clearScene()

        binding?.feedback?.removeCallbacks(hideFeedback)
        effects?.release()
        effects = null
        collectionSounds.clear()
        binding = null
        container = null
        currentCrystal = null

        permissionPending = false
        mode = Mode.CHECKING

        super.onDestroyView()
    }
}
