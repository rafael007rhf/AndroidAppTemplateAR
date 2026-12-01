package com.ifpr.androidapptemplatear.ui

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import com.ifpr.androidapptemplatear.R
import com.ifpr.androidapptemplatear.databinding.FragmentChangeobjectBinding
import com.ifpr.androidapptemplatear.databinding.ItemCrystalBinding

class ChangeObjectFragment : Fragment(R.layout.fragment_changeobject) {
    private val game: GameViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val ui = FragmentChangeobjectBinding.bind(view)
        Crystal.entries.forEach { crystal ->
            val item = ItemCrystalBinding.inflate(layoutInflater, ui.categoryContainer, true)
            val (label, color) = when (crystal) {
                Crystal.BLUE -> R.string.crystal_blue to R.color.crystal_blue
                Crystal.GREEN -> R.string.crystal_green to R.color.crystal_green
                Crystal.PURPLE -> R.string.crystal_purple to R.color.crystal_purple
            }
            item.crystalIcon.setColorFilter(requireContext().getColor(color))
            item.crystalName.setText(label)
            item.crystalValue.text = getString(R.string.crystal_value, crystal.points)
            item.showCrystal.contentDescription = getString(R.string.show_crystal, getString(label))
            item.showCrystal.setOnClickListener {
                if (!game.select(crystal)) return@setOnClickListener
                val nav = findNavController()
                if (!nav.popBackStack(R.id.navigation_camera, false)) {
                    nav.navigate(R.id.navigation_camera)
                }
            }
        }
    }
}
