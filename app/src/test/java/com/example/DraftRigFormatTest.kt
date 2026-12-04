package com.example

import com.example.data.DraftRigProjectPackager
import com.example.engine.audio.LipSyncFrame
import com.example.engine.audio.LipSyncViseme
import com.example.engine.model.AudioTrackData
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.MaterialData
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DraftRigFormatTest {

    private fun createTempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile()

    @Test
    fun magicHeaderExclusivityPreventsGenericZipReaders() {
        val workDir = createTempDir("draftrig_magic_")
        try {
            val scene = SceneDocument(
                projectId = "orig_magic_proj",
                projectName = "Magic Header Scene"
            )
            val outFile = File(workDir, "exclusive.${DraftRigProjectPackager.FILE_EXTENSION}")
            val exportRes = DraftRigProjectPackager.exportProjectToFile(scene, outFile)
            assertTrue("Export should succeed", exportRes.isSuccess)
            assertTrue("Exported .draftrig file must exist", outFile.exists())

            val rawBytes = outFile.readBytes()
            assertTrue("File must be larger than 8-byte header", rawBytes.size > 8)

            // Exact 8-byte proprietary magic header "DR3D0001"
            val actualHeader = rawBytes.copyOfRange(0, 8)
            assertArrayEquals(DraftRigProjectPackager.MAGIC_HEADER, actualHeader)
            assertEquals("DR3D0001", String(actualHeader, Charsets.US_ASCII))

            // Generic ZIP readers must NOT recognize it as a standard plain ZIP
            ZipInputStream(FileInputStream(outFile)).use { zis ->
                assertNull(
                    "Standard ZipInputStream should not see entries in a .draftrig file",
                    zis.nextEntry
                )
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun roundTripPreservesTexturesAudioCinematicCameraLipSyncAndCloth() {
        val workDir = createTempDir("draftrig_rt_")
        val srcAssetsDir = File(workDir, "src_assets").apply { mkdirs() }
        val extractRoot = File(workDir, "extracted").apply { mkdirs() }
        try {
            val albedoBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
            val normalBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7, 6)
            val mediaBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 42, 43, 44)
            val audioBytes = "RIFF\u0024\u0000\u0000\u0000WAVEfmt_dummy_audio_payload_12345".toByteArray(Charsets.US_ASCII)

            val albedoFile = File(srcAssetsDir, "hero_albedo.png").apply { writeBytes(albedoBytes) }
            val normalFile = File(srcAssetsDir, "hero_normal.png").apply { writeBytes(normalBytes) }
            val mediaFile = File(srcAssetsDir, "backdrop_card.jpg").apply { writeBytes(mediaBytes) }
            val audioFile = File(srcAssetsDir, "dialogue_odia.wav").apply { writeBytes(audioBytes) }

            val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
                CharacterBuildSpec(name = "Hero Character", styleId = "char_desi_hero")
            ).let { base ->
                base.copy(
                    id = "hero_node_1",
                    material = base.material.copy(
                        texturePath = albedoFile.absolutePath,
                        normalMapPath = normalFile.absolutePath
                    )
                )
            }

            val clothNode = SceneNode(
                id = "cloth_dupatta",
                name = "Hero Dupatta",
                nodeType = NodeType.MESH,
                primitiveKind = PrimitiveKind.PLANE,
                transform = Transform3D(position = Vec3(0f, 1.4f, 0f)),
                cloth = ClothSimConfig(
                    preset = ClothPreset.DUPATTA,
                    windDirection = Vec3(0.8f, 0.2f, 0.5f),
                    windStrength = 4.6f,
                    gustFrequency = 3.1f,
                    damping = 0.98f,
                    iterations = 5,
                    cols = 14,
                    rows = 11
                )
            )

            val mediaNode = SceneNode(
                id = "media_backdrop",
                name = "Studio Card",
                nodeType = NodeType.MEDIA_PLANE,
                primitiveKind = PrimitiveKind.PLANE,
                mediaPlane = MediaPlaneData(
                    localCachePath = mediaFile.absolutePath,
                    billboard = true
                )
            )

            val camNode = SceneNode(
                id = "cam_director",
                name = "Director Cam",
                nodeType = NodeType.CAMERA,
                transform = Transform3D(position = Vec3(2f, 2.5f, 6f)),
                camera = CameraData(
                    fov = 38f,
                    isActive = true,
                    lookAtTargetNodeId = hero.id,
                    lookAtHeightOffset = 1.55f,
                    followTargetOffset = true,
                    shakePreset = CameraShakePreset.IMPACT,
                    shakeIntensity = 0.62f,
                    shakeFrequency = 8.5f,
                    dutchRollDeg = 12.5f
                )
            )

            val lipSyncFrames = listOf(
                LipSyncFrame(LipSyncViseme.SILENCE_MBP, 0.02f, 0.0f, 0.96f, 0.0f, 0.0f),
                LipSyncFrame(LipSyncViseme.AA, 0.84f, 0.92f, 1.04f, 0.15f, 0.78f),
                LipSyncFrame(LipSyncViseme.EE_II, 0.61f, 0.44f, 1.24f, 0.72f, 0.50f),
                LipSyncFrame(LipSyncViseme.OO_UU, 0.70f, 0.58f, 0.68f, 0.05f, 0.62f)
            )

            val original = SceneDocument(
                projectId = "orig_proj_1",
                projectName = "Village Action Shot",
                nodes = listOf(hero, clothNode, mediaNode, camNode),
                timeline = TimelineState(
                    fps = 30,
                    totalFrames = 120,
                    cameraCuts = listOf(
                        CameraCutMarker(
                            id = "cut_0",
                            frame = 0,
                            cameraNodeId = camNode.id,
                            blendFrames = 0,
                            label = "Establishing"
                        ),
                        CameraCutMarker(
                            id = "cut_45",
                            frame = 45,
                            cameraNodeId = camNode.id,
                            blendFrames = 12,
                            label = "Impact Push"
                        )
                    )
                ),
                audioTrack = AudioTrackData(
                    localCachePath = audioFile.absolutePath,
                    displayName = "dialogue_odia.wav",
                    durationMs = 4200L,
                    driveAutoLipSync = true,
                    lipSyncFrames = lipSyncFrames,
                    lipSyncSampleRateHz = 30,
                    lipSyncSensitivity = 1.25f,
                    lipSyncNoiseGate = 0.09f,
                    lipSyncTargetNodeId = hero.id,
                    lipSyncSpeechHeadMotion = true
                )
            )

            val archiveFile = File(workDir, "village_action_shot.draftrig")
            val exportRes = DraftRigProjectPackager.exportProjectToFile(original, archiveFile)
            assertTrue("Export failed: ${exportRes.exceptionOrNull()}", exportRes.isSuccess)

            // Delete original source assets to prove 100% self-contained portability
            srcAssetsDir.deleteRecursively()
            assertFalse(albedoFile.exists())
            assertFalse(audioFile.exists())

            val importRes = FileInputStream(archiveFile).use { fis ->
                DraftRigProjectPackager.importProjectFromStream(fis, extractRoot)
            }
            assertTrue("Import failed: ${importRes.exceptionOrNull()}", importRes.isSuccess)
            val restored = importRes.getOrThrow()

            // Fresh projectId assigned on import; projectName preserved
            assertNotEquals("Imported project must receive a fresh projectId", original.projectId, restored.projectId)
            assertEquals(original.projectName, restored.projectName)
            assertEquals(4, restored.nodes.size)

            // Textures & media plane remapped to extracted files with byte-for-byte parity
            val rHero = restored.nodes.first { it.id == hero.id }
            val rAlbedoFile = File(rHero.material.texturePath!!)
            val rNormalFile = File(rHero.material.normalMapPath!!)
            assertTrue("Extracted albedo texture must exist", rAlbedoFile.exists())
            assertTrue("Extracted normal texture must exist", rNormalFile.exists())
            assertTrue(rAlbedoFile.absolutePath.startsWith(extractRoot.absolutePath))
            assertArrayEquals(albedoBytes, rAlbedoFile.readBytes())
            assertArrayEquals(normalBytes, rNormalFile.readBytes())

            val rMedia = restored.nodes.first { it.id == mediaNode.id }
            val rMediaFile = File(rMedia.mediaPlane!!.localCachePath!!)
            assertTrue("Extracted media plane asset must exist", rMediaFile.exists())
            assertArrayEquals(mediaBytes, rMediaFile.readBytes())

            // Cloth config preserved
            val rCloth = restored.nodes.first { it.id == clothNode.id }.cloth
            assertNotNull(rCloth)
            assertEquals(ClothPreset.DUPATTA, rCloth!!.preset)
            assertEquals(4.6f, rCloth.windStrength, 1e-4f)
            assertEquals(3.1f, rCloth.gustFrequency, 1e-4f)
            assertEquals(14, rCloth.cols)
            assertEquals(11, rCloth.rows)

            // Cinematic camera & multi-camera cuts preserved
            val rCam = restored.nodes.first { it.id == camNode.id }.camera!!
            assertEquals(hero.id, rCam.lookAtTargetNodeId)
            assertEquals(1.55f, rCam.lookAtHeightOffset, 1e-4f)
            assertTrue(rCam.followTargetOffset)
            assertEquals(CameraShakePreset.IMPACT, rCam.shakePreset)
            assertEquals(0.62f, rCam.shakeIntensity, 1e-4f)
            assertEquals(8.5f, rCam.shakeFrequency, 1e-4f)
            assertEquals(12.5f, rCam.dutchRollDeg, 1e-4f)

            assertEquals(2, restored.timeline.cameraCuts.size)
            assertEquals(45, restored.timeline.cameraCuts[1].frame)
            assertEquals(12, restored.timeline.cameraCuts[1].blendFrames)
            assertEquals("Impact Push", restored.timeline.cameraCuts[1].label)

            // Audio file + Pro Lip-Sync frames preserved
            val rAudio = restored.audioTrack!!
            val rAudioFile = File(rAudio.localCachePath!!)
            assertTrue("Extracted audio file must exist", rAudioFile.exists())
            assertArrayEquals(audioBytes, rAudioFile.readBytes())
            assertEquals(4, rAudio.lipSyncFrames.size)
            assertEquals(LipSyncViseme.AA, rAudio.lipSyncFrames[1].viseme)
            assertEquals(0.92f, rAudio.lipSyncFrames[1].mouthOpen, 1e-4f)
            assertEquals(LipSyncViseme.EE_II, rAudio.lipSyncFrames[2].viseme)
            assertEquals(hero.id, rAudio.lipSyncTargetNodeId)
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun rejectsCorruptedMagicHeaderAndTamperedSceneSha256() {
        val workDir = createTempDir("draftrig_corrupt_")
        val extractRoot = File(workDir, "extracted").apply { mkdirs() }
        try {
            val scene = SceneDocument(projectId = "sec_proj", projectName = "Integrity Test")
            val validFile = File(workDir, "valid.draftrig")
            assertTrue(DraftRigProjectPackager.exportProjectToFile(scene, validFile).isSuccess)

            // 1. Corrupt magic header byte
            val badHeaderBytes = validFile.readBytes().also { it[0] = 'X'.code.toByte() }
            val badHeaderRes = DraftRigProjectPackager.importProjectFromStream(
                ByteArrayInputStream(badHeaderBytes),
                extractRoot
            )
            assertTrue("Corrupted magic header must fail", badHeaderRes.isFailure)
            assertEquals(
                "Not a valid .draftrig project file.",
                badHeaderRes.exceptionOrNull()?.message
            )

            // 2. Keep valid magic header and original manifest.json (with original SHA-256), but tamper scene.json
            val validBytes = validFile.readBytes()
            val zipPayload = validBytes.copyOfRange(8, validBytes.size)
            var originalManifest: ByteArray? = null
            var originalScene: ByteArray? = null
            ZipInputStream(ByteArrayInputStream(zipPayload)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    val data = zis.readBytes()
                    when (e.name) {
                        "manifest.json" -> originalManifest = data
                        "scene.json" -> originalScene = data
                    }
                    zis.closeEntry()
                }
            }
            assertNotNull(originalManifest)
            assertNotNull(originalScene)

            val tamperedScene = (String(originalScene!!, Charsets.UTF_8) + " ").toByteArray(Charsets.UTF_8)
            val tamperedArchive = ByteArrayOutputStream().apply {
                write(DraftRigProjectPackager.MAGIC_HEADER)
                ZipOutputStream(this).use { zos ->
                    zos.putNextEntry(ZipEntry("manifest.json"))
                    zos.write(originalManifest!!)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("scene.json"))
                    zos.write(tamperedScene)
                    zos.closeEntry()
                    zos.putNextEntry(ZipEntry("textures/0_temp.png"))
                    zos.write(byteArrayOf(1, 2, 3, 4))
                    zos.closeEntry()
                }
            }.toByteArray()

            val tamperedRes = DraftRigProjectPackager.importProjectFromStream(
                ByteArrayInputStream(tamperedArchive),
                extractRoot
            )
            assertTrue("Tampered scene.json must fail SHA-256 check", tamperedRes.isFailure)
            val errMsg = tamperedRes.exceptionOrNull()?.message.orEmpty()
            assertTrue("Error should report SHA-256 integrity failure, got: $errMsg", errMsg.contains("SHA-256"))
            assertTrue(
                "Failed import must clean up any extracted directory",
                extractRoot.listFiles().orEmpty().isEmpty()
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun blocksZipSlipTraversalEntriesSafely() {
        val workDir = createTempDir("draftrig_zipslip_")
        val extractRoot = File(workDir, "extracted").apply { mkdirs() }
        try {
            fun buildMaliciousArchive(evilEntryName: String): ByteArray {
                return ByteArrayOutputStream().apply {
                    write(DraftRigProjectPackager.MAGIC_HEADER)
                    ZipOutputStream(this).use { zos ->
                        zos.putNextEntry(ZipEntry(evilEntryName))
                        zos.write("malicious payload".toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }.toByteArray()
            }

            val res1 = DraftRigProjectPackager.importProjectFromStream(
                ByteArrayInputStream(buildMaliciousArchive("../escape.txt")),
                extractRoot
            )
            assertTrue("Parent traversal ../escape.txt must be blocked", res1.isFailure)
            assertFalse("Escape file must never be created", File(workDir, "escape.txt").exists())
            assertFalse("Escape file inside extractRoot must not exist", File(extractRoot, "escape.txt").exists())

            val res2 = DraftRigProjectPackager.importProjectFromStream(
                ByteArrayInputStream(buildMaliciousArchive("textures/../../escape2.txt")),
                extractRoot
            )
            assertTrue("Nested traversal textures/../../escape2.txt must be blocked", res2.isFailure)
            assertFalse("Nested escape file must never be created", File(workDir, "escape2.txt").exists())
            assertFalse("Nested escape file must not exist in extractRoot", File(extractRoot, "escape2.txt").exists())
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun headerAndFileNameDiscriminationRejectsOtherFormats() {
        // Magic header discrimination
        assertTrue(DraftRigProjectPackager.isDraftRigHeader("DR3D0001PK\u0003\u0004".toByteArray(Charsets.US_ASCII)))
        assertFalse(DraftRigProjectPackager.isDraftRigHeader("glTF\u0002\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)))
        assertFalse(DraftRigProjectPackager.isDraftRigHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00)))
        assertFalse(DraftRigProjectPackager.isDraftRigHeader("v 0 0 0\n".toByteArray(Charsets.US_ASCII)))
        assertFalse(DraftRigProjectPackager.isDraftRigHeader("DR3D000".toByteArray(Charsets.US_ASCII)))
        assertFalse(DraftRigProjectPackager.isDraftRigHeader(ByteArray(0)))

        // Filename discrimination
        assertTrue(ExternalModelUriValidator.isDraftRigFileName("movie.draftrig"))
        assertTrue(ExternalModelUriValidator.isDraftRigFileName("MOVIE.DRAFTRIG"))
        assertTrue(ExternalModelUriValidator.isDraftRigFileName("folder/My_Scene.DraftRig"))
        assertFalse(ExternalModelUriValidator.isDraftRigFileName("hero.glb"))
        assertFalse(ExternalModelUriValidator.isDraftRigFileName("archive.zip"))
        assertFalse(ExternalModelUriValidator.isDraftRigFileName("mesh.obj"))
        assertFalse(ExternalModelUriValidator.isDraftRigFileName(null))
        assertFalse(ExternalModelUriValidator.isDraftRigFileName(""))
    }
}
