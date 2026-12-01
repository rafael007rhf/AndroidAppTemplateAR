package com.ifpr.androidapptemplatear

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ifpr.androidapptemplatear.databinding.ActivityMainBinding
import com.ifpr.androidapptemplatear.databinding.DialogGameOverBinding
import com.ifpr.androidapptemplatear.ui.GameViewModel
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val game: GameViewModel by viewModels()
    private var gameOverDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { view, insets ->
            val safeArea = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val host = supportFragmentManager.findFragmentById(R.id.nav_host_fragment_activity_main)
            as NavHostFragment
        val nav = host.navController
        ui.navView.setupWithNavController(nav)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                game.state.collect { state ->
                    if (state.isOver && gameOverDialog == null) {
                        showGameOver(state.score) {
                            if (nav.currentDestination?.id != R.id.navigation_camera &&
                                !nav.popBackStack(R.id.navigation_camera, false)
                            ) {
                                nav.navigate(R.id.navigation_camera)
                            }
                            game.restart()
                        }
                    } else if (!state.isOver) {
                        dismissGameOver()
                    }
                }
            }
        }
    }

    private fun showGameOver(score: Int, onRestart: () -> Unit) {
        val content = DialogGameOverBinding.inflate(layoutInflater)
        content.finalScore.text = getString(R.string.crystal_value, score)
        content.restart.setOnClickListener { onRestart() }
        gameOverDialog = MaterialAlertDialogBuilder(this)
            .setView(content.root)
            .setCancelable(false)
            .create()
            .also { dialog ->
                dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                dialog.show()
            }
    }

    private fun dismissGameOver() {
        gameOverDialog?.dismiss()
        gameOverDialog = null
    }

    override fun onDestroy() {
        dismissGameOver()
        super.onDestroy()
    }
}
