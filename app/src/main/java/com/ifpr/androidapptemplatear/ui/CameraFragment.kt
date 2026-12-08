package com.ifpr.androidapptemplatear.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.ar.core.Config
import com.google.ar.core.TrackingState
import com.ifpr.androidapptemplatear.R
import com.ifpr.androidapptemplatear.databinding.FragmentCameraBinding
import io.github.sceneview.ar.node.ArModelNode
import io.github.sceneview.ar.node.PlacementMode
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.model.GLBLoader
import io.github.sceneview.model.Model
import io.github.sceneview.model.destroy
import kotlinx.coroutines.launch

class CameraFragment : Fragment(R.layout.fragment_camera) {
    private val game: GameViewModel by activityViewModels()
    private var binding: FragmentCameraBinding? = null
    private var node: ArModelNode? = null
    private var model: Model? = null
    private var loadedCrystal: Crystal? = null
    private var cameraFailed = false
    private var modelFailed = false
    private var cameraTracking = false
    private var yaw = 0f
    private var lastTouchX = 0f
    private var music: MediaPlayer? = null
    private var effects: SoundPool? = null
    private val collectionSounds = mutableMapOf<Crystal, Int>()
    private val hideFeedback = Runnable { binding?.feedback?.isVisible = false }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ui = FragmentCameraBinding.bind(view)
        binding = ui
        game.movement.newCoordinateSpace()
        ui.sceneView.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
        ui.sceneView.planeRenderer.isVisible = false
        ui.sceneView.onArSessionResumed = {
            cameraFailed = false
            cameraTracking = false
            game.movement.newCoordinateSpace()
            renderControls()
        }
        ui.sceneView.onArSessionFailed = { error ->
            Log.w(TAG, "Could not start ARCore", error)
            cameraFailed = true
            cameraTracking = false
            game.movement.clearTracking()
            renderControls()
        }
        ui.sceneView.onArFrame = { frame ->
            cameraTracking = frame.camera.trackingState == TrackingState.TRACKING
            if (cameraTracking) {
                val pose = frame.camera.pose
                game.movement.updatePosition(pose.tx(), pose.tz())
            } else {
                game.movement.clearTracking()
            }
            renderControls()
        }
        ui.sceneView.setOnTouchListener { _, event -> rotateCrystal(event) }
        ui.place.setOnClickListener { placeCrystal() }
        ui.collect.setOnClickListener { collectCrystal() }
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
                    if (loadedCrystal != crystal) loadCrystal(crystal)
                    renderControls()
                }
            }
        }
    }

    private fun loadCrystal(crystal: Crystal?) {
        clearCrystal()
        val ui = binding ?: return
        loadedCrystal = crystal
        modelFailed = false
        if (crystal == null) return

        // These local, texture-free crystal models are small enough to load synchronously.
        val loaded = runCatching { GLBLoader.loadModelSync(requireContext(), crystal.asset) }
            .onFailure { Log.e(TAG, "Could not load ${crystal.asset}", it) }
            .getOrNull()
        if (loaded == null) {
            modelFailed = true
            return
        }

        model = loaded
        node = ArModelNode(
            ui.sceneView.engine,
            PlacementMode.BEST_AVAILABLE,
            Position(0f, -0.40f, -1f)
        ).apply {
            setModelInstance(loaded.instance, scaleToUnits = 0.28f, centerOrigin = Position(0f, -1f, 0f))
            isEditable = false
            isVisible = false
            ui.sceneView.addChild(this)
        }
    }

    private fun placeCrystal() {
        val crystalNode = node ?: return
        if (!game.canPlay() || !cameraTracking || !game.movement.canPlace ||
            crystalNode.isAnchored || !crystalNode.isTracking
        ) return
        val anchor = runCatching { crystalNode.anchor() }
            .onFailure { Log.w(TAG, "Could not anchor the crystal", it) }
            .getOrNull()
        if (anchor == null) {
            crystalNode.hitResult = null
            crystalNode.lastTrackingHitResult = null
        } else {
            game.recordPlacement()
            crystalNode.isVisible = true
        }
        renderControls()
    }

    private fun collectCrystal() {
        val ui = binding ?: return
        val crystalNode = node?.takeIf { it.isAnchored } ?: return
        val crystal = loadedCrystal ?: return
        val points = game.collect()
        if (points == 0) return

        resetPlacement(crystalNode)
        collectionSounds[crystal]?.let { effects?.play(it, 0.85f, 0.85f, 1, 0, 1f) }
        ui.feedback.text = getString(R.string.points_gained, points)
        ui.feedback.isVisible = true
        ui.feedback.removeCallbacks(hideFeedback)
        ui.feedback.postDelayed(hideFeedback, 1800)
        renderControls()
    }

    private fun resetPlacement(crystalNode: ArModelNode) {
        crystalNode.isVisible = false
        crystalNode.detachAnchor()
        crystalNode.hitResult = null
        crystalNode.lastTrackingHitResult = null
        crystalNode.modelRotation = Rotation(0f, 0f, 0f)
        yaw = 0f
    }

    private fun rotateCrystal(event: MotionEvent): Boolean {
        val crystalNode = node?.takeIf { it.isAnchored && game.canPlay() } ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> lastTouchX = event.x
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1) {
                    val delta = (event.x - lastTouchX) / resources.displayMetrics.density
                    yaw = (yaw + delta * 1.4f) % 360f
                    crystalNode.modelRotation = Rotation(0f, yaw, 0f)
                }
                lastTouchX = event.x
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastTouchX = event.getX(if (event.actionIndex == 0) 1 else 0)
            }
        }
        return true
    }

    private fun renderControls() {
        val ui = binding ?: return
        val state = game.state.value
        val placed = node?.isAnchored == true
        val canPosition = cameraTracking && game.movement.canPlace &&
            node?.isTracking == true && !placed && !state.isOver
        ui.place.isEnabled = canPosition
        ui.collect.isEnabled = placed && !state.isOver
        ui.reticle.isVisible = state.crystal != null && !state.isOver && !placed && !cameraFailed &&
            !modelFailed
        val message = when {
            state.isOver -> R.string.round_finished
            cameraFailed && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED -> R.string.camera_permission
            cameraFailed -> R.string.camera_unavailable
            state.crystal == null -> R.string.select_to_start
            modelFailed -> R.string.crystal_load_failed
            placed -> R.string.crystal_placed
            cameraTracking && !game.movement.canPlace -> R.string.walk_instruction
            canPosition -> R.string.place_instruction
            else -> R.string.scan_surface
        }
        val instruction = if (message == R.string.walk_instruction) {
            val centimeters = kotlin.math.ceil(game.movement.remainingMeters * 100f).toInt()
            getString(message, centimeters)
        } else {
            getString(message)
        }
        if (ui.instructions.tag != instruction) {
            ui.instructions.tag = instruction
            ui.instructions.text = instruction
        }
    }

    private fun loadCollectionSounds() {
        val pool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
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
        cameraTracking = false
        game.movement.clearTracking()
        effects?.autoPause()
        music?.release()
        music = null
        super.onPause()
    }

    private fun clearCrystal() {
        binding?.feedback?.let {
            it.removeCallbacks(hideFeedback)
            it.isVisible = false
        }
        node?.let {
            resetPlacement(it)
            it.setModelInstance(null)
            it.destroy()
        }
        node = null
        model?.destroy()
        model = null
        loadedCrystal = null
    }

    override fun onDestroyView() {
        binding?.sceneView?.apply {
            onArFrame = null
            onArSessionResumed = null
            onArSessionFailed = null
        }
        clearCrystal()
        effects?.release()
        effects = null
        collectionSounds.clear()
        binding = null
        game.movement.newCoordinateSpace()
        cameraTracking = false
        cameraFailed = false
        modelFailed = false
        super.onDestroyView()
    }

    private companion object {
        const val TAG = "CrystalCamera"
    }
}
