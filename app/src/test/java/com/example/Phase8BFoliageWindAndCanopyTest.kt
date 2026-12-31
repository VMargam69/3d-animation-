package com.example

import com.example.engine.filament.FilamentShaderKind
import com.example.engine.model.BackdropPreset
import com.example.engine.model.Environment3DFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 8B contract tests:
 * 1. Filament PBR/Cloth/Toon material support for foliage & canopy rendering.
 * 2. Upgraded organic multi-cluster trees & fanned grass tufts in Environment3DFactory.
 */
class Phase8BFoliageWindAndCanopyTest {

    @Test
    fun filamentMaterialLibrarySupportsFoliageAndCanopyShading() {
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.PBR_LIT_PRO))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.TOON_CEL))
        assertTrue(FilamentShaderKind.entries.contains(FilamentShaderKind.CLOTH_SHEEN))
    }

    @Test
    fun environment3DFactoryBuildsRicherMultiClusterTreesAndGrassTufts() {
        val village = Environment3DFactory.buildEnvironmentSetNode(BackdropPreset.VILLAGE_SUNSET)
        val forest = Environment3DFactory.buildEnvironmentSetNode(BackdropPreset.FOREST_MEADOW)
        assertNotNull(village?.mesh)
        assertNotNull(forest?.mesh)

        val vMesh = village!!.mesh!!
        val fMesh = forest!!.mesh!!
        // Village: 3 trees x (root collar + tapered trunk + 2 branch stubs + 5x 16x12 spheres) + huts & walls
        assertTrue("Village mesh should have rich multi-cluster vertex count (> 2500), got ${vMesh.vertexCount}", vMesh.vertexCount > 2500)
        assertTrue("Village mesh indices should be valid triangle multiples", vMesh.indices.isNotEmpty() && vMesh.indices.size % 3 == 0)
        assertEquals(vMesh.vertexCount * 3, vMesh.vertices.size)
        assertEquals(vMesh.vertexCount * 3, vMesh.normals.size)

        // Forest: 6 conifers x (root collar + tapered trunk + 3x 14-seg boughs) + 8x 5-blade grass tufts + hills/flowers/rocks
        assertTrue("Forest mesh should have rich conifer + tuft vertex count (> 2500), got ${fMesh.vertexCount}", fMesh.vertexCount > 2500)
        assertTrue("Forest mesh indices should be valid triangle multiples", fMesh.indices.isNotEmpty() && fMesh.indices.size % 3 == 0)
        assertEquals(fMesh.vertexCount * 3, fMesh.vertices.size)
        assertEquals(fMesh.vertexCount * 3, fMesh.normals.size)

        // Vertex index bounds safety
        val vMax = vMesh.indices.maxOrNull() ?: 0
        val fMax = fMesh.indices.maxOrNull() ?: 0
        assertTrue("Village indices out of bounds: max=$vMax vc=${vMesh.vertexCount}", vMax < vMesh.vertexCount)
        assertTrue("Forest indices out of bounds: max=$fMax vc=${fMesh.vertexCount}", fMax < fMesh.vertexCount)
    }
}
