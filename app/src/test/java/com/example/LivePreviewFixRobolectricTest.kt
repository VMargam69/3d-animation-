package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.SpeakingMode
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LivePreviewFixRobolectricTest {

    @Test
    fun fullBodyLive3DPreviewStartsLoopingPlaybackAndStopsOnRevertAndCancel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(com.example.engine.model.PrimitiveKind.CUBE)
        assertFalse(vm.uiState.value.scene.timeline.isPlaying)

        val firstAnim = FullBodyAnimationCatalog.allAnimations.first().id
        val secondAnim = FullBodyAnimationCatalog.allAnimations.drop(1).first().id

        vm.beginFullBodyPreview()
        vm.updateFullBodyPreview(firstAnim, 0f)
        assertTrue(
            "Full-body Live 3D preview must start timeline playback automatically",
            vm.uiState.value.scene.timeline.isPlaying
        )
        assertTrue(
            "Full-body Live 3D preview must enable looping playback",
            vm.uiState.value.scene.timeline.isLooping
        )

        // Switching to a second clip while Live 3D is active must keep playback running
        vm.updateFullBodyPreview(secondAnim, 45f)
        assertTrue(
            "Switching clips in Live 3D preview must keep playback active",
            vm.uiState.value.scene.timeline.isPlaying
        )

        vm.revertFullBodyPreview()
        assertFalse(
            "Reverting Live 3D preview must stop playback cleanly",
            vm.uiState.value.scene.timeline.isPlaying
        )

        vm.updateFullBodyPreview(firstAnim, null)
        assertTrue(vm.uiState.value.scene.timeline.isPlaying)

        vm.cancelFullBodyPreview()
        assertFalse(
            "Cancelling Live 3D preview must stop playback cleanly",
            vm.uiState.value.scene.timeline.isPlaying
        )
    }

    @Test
    fun modularActionControlLive3DPreviewStartsLoopingPlaybackAndStopsOnRevert() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(com.example.engine.model.PrimitiveKind.SPHERE)
        assertFalse(vm.uiState.value.scene.timeline.isPlaying)

        vm.beginModularControlPreview()
        vm.updateModularControlPreview(
            ModularControlSelection(
                speakingMode = SpeakingMode.YES,
                speed = 1.0f,
                intensity = 1.0f
            )
        )
        assertTrue(
            "Action Control Live 3D preview must start timeline playback automatically",
            vm.uiState.value.scene.timeline.isPlaying
        )
        assertTrue(vm.uiState.value.scene.timeline.isLooping)

        vm.revertModularControlPreview()
        assertFalse(
            "Reverting Action Control Live 3D preview must stop playback cleanly",
            vm.uiState.value.scene.timeline.isPlaying
        )

        vm.cancelModularControlPreview()
        assertFalse(vm.uiState.value.scene.timeline.isPlaying)
    }
}
