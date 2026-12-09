package com.example.homepet.character

import java.io.File
import java.io.InputStream

/** Two-step import: stage (extract + validate in a temp folder) then commit (move into place). */
class CharacterImporter(private val root: File) {
    sealed class Stage {
        class Ok(val tmp: File, val base: File, val manifest: CharacterManifest) : Stage()
        class Fail(val errors: List<String>) : Stage()
    }
    enum class Conflict { REJECT, REPLACE, RENAME }

    fun exists(id: String) = File(root, id).exists()

    fun stage(input: InputStream): Stage {
        root.mkdirs()
        root.listFiles()?.filter { it.name.startsWith(".import-") }?.forEach { it.deleteRecursively() }
        val tmp = File(root, ".import-${System.nanoTime()}")
        fun failMsg(msg: String): Stage = fail(tmp, listOf(msg))
        return try {
            ZipSecurity.extract(input, tmp)
            val base = findBase(tmp) ?: return failMsg("character.json was not found in the archive")
            val mf = File(base, "character.json")
            if (mf.length() > 1024 * 1024) return failMsg("character.json is too large")
            val m = ManifestParser.parse(mf.readText())
            val errs = AssetValidator.checkAssets(m, base)
            if (errs.isNotEmpty()) fail(tmp, errs) else Stage.Ok(tmp, base, m)
        } catch (e: ManifestParser.ManifestException) { fail(tmp, e.errors)
        } catch (e: ZipSecurity.ZipRejected) { failMsg(e.message ?: "Rejected archive")
        } catch (e: Exception) { failMsg("Could not read the archive: ${e.message}") }
    }

    private fun fail(tmp: File, errs: List<String>): Stage { tmp.deleteRecursively(); return Stage.Fail(errs) }

    private fun findBase(tmp: File): File? {
        if (File(tmp, "character.json").isFile) return tmp
        val dirs = tmp.listFiles()?.filter { it.isDirectory } ?: return null
        return dirs.singleOrNull { File(it, "character.json").isFile }
    }

    fun commit(s: Stage.Ok, policy: Conflict): CharacterManifest {
        var m = s.manifest
        var target = File(root, m.id)
        var renamed = false
        if (target.exists()) when (policy) {
            Conflict.REJECT -> { s.tmp.deleteRecursively(); throw IllegalStateException("Character '${m.id}' already exists") }
            Conflict.REPLACE -> target.deleteRecursively()
            Conflict.RENAME -> {
                var n = 2
                while (File(root, "${m.id}_$n").exists()) n++
                m = m.copy(id = "${m.id}_$n"); target = File(root, m.id); renamed = true
            }
        }
        if (!s.base.renameTo(target)) s.base.copyRecursively(target, true)
        s.tmp.deleteRecursively()
        if (renamed) File(target, "character.json").writeText(ManifestParser.toJson(m))
        return m
    }

    fun discard(s: Stage.Ok) { s.tmp.deleteRecursively() }
}
