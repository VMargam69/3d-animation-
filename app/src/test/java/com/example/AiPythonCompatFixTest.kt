package com.example

import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Surgical verification test for AI-proof Python kwarg aliases, upgraded `add_loft_limb`,
 * inline `dpy.get(name).location/rotation/scale` Blender proxy, and strict 280/280 4-Way Sync.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiPythonCompatFixTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun testAddPartAcceptsEmissiveAlias() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_part(
                name='Hero_Watch_Face',
                kind='cylinder',
                pos=(0.515, 0.935, 0.075),
                size=(0.048, 0.014, 0.048),
                rot=(80, 0, 0),
                color='#0EA5E9',
                roughness=0.15,
                emissive=0.85
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "WatchTest"), script)
        assertTrue("Expected script to succeed, error=${res.error}", res.ok)
        val watch = res.scene.nodes.firstOrNull { it.name == "Hero_Watch_Face" }
        assertNotNull("Hero_Watch_Face node must exist", watch)
        assertTrue("emissionStrength must be >= 0.84f (was ${watch!!.material.emissionStrength})", watch.material.emissionStrength >= 0.84f)
        assertEquals(0.15f, watch.material.roughness, 1e-3f)
    }

    @Test
    fun testAddLoftLimbAcceptsPosRotRoughnessMetallicParent() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_part(name='Hero_Root', kind='cube', pos=(0.0, 0.0, 0.0), size=(0.1, 0.1, 0.1), color='#111827')
            dpy.add_loft_limb(
                name='Hero_Coat_Back',
                rings_csv='0.68,0.23,0.07;0.95,0.19,0.07;1.43,0.22,0.08',
                pos=(0.0, 0.0, -0.06),
                rot=(2.0, 10.0, 0.0),
                color='#1E293B',
                roughness=0.72,
                metallic=0.1,
                parent='Hero_Root'
            )
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "CoatTest"), script)
        assertTrue("Expected script to succeed, error=${res.error}", res.ok)
        val root = res.scene.nodes.firstOrNull { it.name == "Hero_Root" }
        val coat = res.scene.nodes.firstOrNull { it.name == "Hero_Coat_Back" }
        assertNotNull("Hero_Root must exist", root)
        assertNotNull("Hero_Coat_Back must exist", coat)
        assertEquals(-0.06f, coat!!.transform.position.z, 1e-4f)
        assertEquals(2.0f, coat.transform.rotation.x, 1e-4f)
        assertEquals(10.0f, coat.transform.rotation.y, 1e-4f)
        assertEquals(0.72f, coat.material.roughness, 1e-4f)
        assertEquals(0.1f, coat.material.metallic, 1e-4f)
        assertEquals(root!!.id, coat.parentId)
    }

    @Test
    fun testInlineDpyGetProxyLocationRotationScaleAndAliases() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_loft_limb(
                name='Hero_Coat_Back',
                rings_csv='0.68,0.23,0.07;0.95,0.19,0.07;1.43,0.22,0.08',
                pos=(0.0, 0.0, -0.06),
                color='#1E293B',
                roughness=0.72,
                metallic=0.1
            )
            dpy.get('Hero_Coat_Back').location = (0.0, 0.25, -0.12)
            dpy.get('Hero_Coat_Back').rotation = (0.0, 15.0, 0.0)
            dpy.get('Hero_Coat_Back').scale = (1.0, 1.05, 1.0)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "ProxyTest"), script)
        assertTrue("Expected inline dpy.get proxy to succeed, error=${res.error}", res.ok)
        val coat = res.scene.nodes.firstOrNull { it.name == "Hero_Coat_Back" }
        assertNotNull("Hero_Coat_Back must exist", coat)
        assertEquals(0.0f, coat!!.transform.position.x, 1e-4f)
        assertEquals(0.25f, coat.transform.position.y, 1e-4f)
        assertEquals(-0.12f, coat.transform.position.z, 1e-4f)
        assertEquals(15.0f, coat.transform.rotation.y, 1e-4f)
        assertEquals(1.05f, coat.transform.scale.y, 1e-4f)

        val aliasProxyScript = """
            import dpy
            dpy.clear_scene()
            dpy.add_part(name='ProxyBox', kind='cube', position=(0.0, 0.0, 0.0))
            dpy.get('ProxyBox').pos = (1.0, 2.0, 3.0)
            dpy.get('ProxyBox').rot = (5.0, 10.0, 15.0)
        """.trimIndent()
        val res2 = DraftRigScriptEngine.runScript(SceneDocument(projectName = "AliasProxyTest"), aliasProxyScript)
        assertTrue("Expected pos/rot proxy aliases to succeed, error=${res2.error}", res2.ok)
        val box = res2.scene.nodes.firstOrNull { it.name == "ProxyBox" }
        assertNotNull(box)
        assertEquals(1.0f, box!!.transform.position.x, 1e-4f)
        assertEquals(2.0f, box.transform.position.y, 1e-4f)
        assertEquals(3.0f, box.transform.position.z, 1e-4f)
        assertEquals(5.0f, box.transform.rotation.x, 1e-4f)
        assertEquals(10.0f, box.transform.rotation.y, 1e-4f)
        assertEquals(15.0f, box.transform.rotation.z, 1e-4f)
    }

    @Test
    fun testMetalnessPositionAliasesAndStrict280Sync() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_part(name='Alias_Part', kind='cube', position=(1, 2, 3), rotation=(10, 20, 30), metalness=0.8, emissive=0.5)
            dpy.add_loft_limb(name='Alias_Limb', rings_csv='0.0,0.1,0.1;0.5,0.08,0.08', location=(0.2, 0.3, 0.4), rotation=(0, 25, 0), metalness=0.6)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "AliasTest"), script)
        assertTrue("Expected aliases to succeed without TypeError, error=${res.error}", res.ok)
        val part = res.scene.nodes.firstOrNull { it.name == "Alias_Part" }
        assertNotNull(part)
        assertEquals(1.0f, part!!.transform.position.x, 1e-4f)
        assertEquals(2.0f, part.transform.position.y, 1e-4f)
        assertEquals(3.0f, part.transform.position.z, 1e-4f)
        assertEquals(10.0f, part.transform.rotation.x, 1e-4f)
        assertEquals(0.8f, part.material.metallic, 1e-4f)
        assertTrue(part.material.emissionStrength >= 0.49f)

        val limb = res.scene.nodes.firstOrNull { it.name == "Alias_Limb" }
        assertNotNull(limb)
        assertEquals(0.2f, limb!!.transform.position.x, 1e-4f)
        assertEquals(0.3f, limb.transform.position.y, 1e-4f)
        assertEquals(0.4f, limb.transform.position.z, 1e-4f)
        assertEquals(25.0f, limb.transform.rotation.y, 1e-4f)
        assertEquals(0.6f, limb.material.metallic, 1e-4f)

        // Strict 4-Way Sync at 280/280
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val matches = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""").findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must keep exactly 280 py_bind ops", 280, matches.size)

        val boundOps = mutableSetOf<String>()
        var maxLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            val op = sig.substringBefore('(').trim()
            assertTrue("Duplicate op '$op'", boundOps.add(op))
            assertFalse("Mutable default in '$sig'", Regex("""=\s*(\[|\{)""").containsMatchIn(sig))
            if (sig.length > maxLen) maxLen = sig.length
        }
        assertEquals(DpyApiRegistry.allOps, boundOps)
        assertTrue("Max py_bind sig must be <= 244 chars (was $maxLen)", maxLen <= 244)
    }
}
