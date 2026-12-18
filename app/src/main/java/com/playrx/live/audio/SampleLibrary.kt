package com.playrx.live.audio

import java.util.UUID

/** The root is "". Only stable IDs go into paths, pad assignments and the clipboard. */
data class SampleFolder(val id: String, val name: String, val parentId: String = "")
data class SampleClipboard(val ids: Set<String>, val cut: Boolean)

sealed interface LibraryEdit {
    data class NewFolder(val parent: String, val name: String) : LibraryEdit
    data class Rename(val id: String, val name: String) : LibraryEdit
    data class Paste(val parent: String, val clipboard: SampleClipboard) : LibraryEdit
    data class Delete(val ids: Set<String>) : LibraryEdit
}

internal data class SampleLibrary(
    val samples: List<SampleInfo> = emptyList(),
    val folders: List<SampleFolder> = emptyList(),
) {
    val byId by lazy { samples.associateBy { it.id } }

    private fun names(parent: String, except: String? = null): MutableSet<String> {
        require(parent.isEmpty() || folders.any { it.id == parent }) { "Folder no longer exists." }
        val taken = mutableSetOf<String>()
        folders.forEach { if (it.parentId == parent && it.id != except) taken += it.name.lowercase() }
        samples.forEach { if (it.folderId == parent && it.id != except) taken += it.name.lowercase() }
        return taken
    }

    private fun MutableSet<String>.reserve(name: String, file: Boolean): String {
        val dot = name.lastIndexOf('.').takeIf { file && it > 0 } ?: name.length
        var candidate = name
        var index = 2
        while (!add(candidate.lowercase())) {
            candidate = name.take(dot) + " (${index++})" + name.drop(dot)
        }
        return candidate
    }

    fun forImport(staged: List<SampleInfo>, parent: String): List<SampleInfo> {
        val taken = names(parent)
        return staged.map { it.copy(folderId = parent, name = taken.reserve(it.name, true)) }
    }

    fun validName(input: String, parent: String, except: String? = null): String {
        val name = input.trim()
        require(name.length <= 255) { "Use 255 characters or fewer." }
        require(name.isNotEmpty() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.isISOControl() }) { "Use a name without slashes or control characters." }
        require(name.lowercase() !in names(parent, except)) { "That name is already in use." }
        return name
    }

    /** Breadth first, so copied children always have a new parent ID available. */
    fun subtree(ids: Set<String>): Set<String> {
        val children = folders.groupBy { it.parentId }
        val included = ids.toMutableSet()
        val queue = ArrayDeque(ids)
        while (queue.isNotEmpty()) {
            children[queue.removeFirst()]?.forEach { if (included.add(it.id)) queue.addLast(it.id) }
        }
        samples.forEach { if (it.folderId in included) included.add(it.id) }
        return included
    }

    fun edit(change: LibraryEdit, copyAudio: (SampleInfo, SampleInfo) -> Unit): SampleLibrary {
        return when (change) {
            is LibraryEdit.NewFolder -> {
                val name = validName(change.name, change.parent)
                copy(folders = folders + SampleFolder(UUID.randomUUID().toString(), name, change.parent))
            }
            is LibraryEdit.Rename -> {
                require(samples.any { it.id == change.id } || folders.any { it.id == change.id }) { "Item no longer exists." }
                copy(
                    samples = samples.map {
                        if (it.id == change.id) it.copy(name = validName(change.name, it.folderId, it.id)) else it
                    },
                    folders = folders.map {
                        if (it.id == change.id) it.copy(name = validName(change.name, it.parentId, it.id)) else it
                    },
                )
            }
            is LibraryEdit.Delete -> {
                val removed = subtree(change.ids)
                copy(samples = samples.filterNot { it.id in removed }, folders = folders.filterNot { it.id in removed })
            }
            is LibraryEdit.Paste -> paste(change.parent, change.clipboard, copyAudio)
        }
    }

    private fun paste(parent: String, clip: SampleClipboard, copyAudio: (SampleInfo, SampleInfo) -> Unit): SampleLibrary {
        val roots = clip.ids
        val folderById = folders.associateBy { it.id }
        require(roots.isNotEmpty() && roots.all { it in folderById || it in byId }) { "Selection no longer exists." }
        val included = subtree(roots)
        require(parent !in included) { "Choose a destination outside the selected folders." }
        val taken = names(parent)
        if (clip.cut) {
            return copy(
                folders = folders.map {
                    if (it.id !in roots || it.parentId == parent) it
                    else it.copy(parentId = parent, name = taken.reserve(it.name, false))
                },
                samples = samples.map {
                    if (it.id !in roots || it.folderId == parent) it
                    else it.copy(folderId = parent, name = taken.reserve(it.name, true))
                },
            )
        }

        val newIds = mutableMapOf<String, String>()
        val copies = included.mapNotNull { id ->
            val folder = folderById[id] ?: return@mapNotNull null
            val newId = UUID.randomUUID().toString()
            newIds[id] = newId
            if (id in roots) SampleFolder(newId, taken.reserve(folder.name, false), parent)
            else folder.copy(id = newId, parentId = newIds.getValue(folder.parentId))
        }
        val audio = samples.filter { it.id in included }.map { source ->
            val id = "${UUID.randomUUID()}_${source.fileName.takeLast(80)}"
            val target = source.copy(
                id = id, fileName = id,
                folderId = if (source.id in roots) parent else newIds.getValue(source.folderId),
                name = if (source.id in roots) taken.reserve(source.name, true) else source.name,
            )
            copyAudio(source, target)
            target
        }
        return SampleLibrary(samples + audio, folders + copies)
    }
}
