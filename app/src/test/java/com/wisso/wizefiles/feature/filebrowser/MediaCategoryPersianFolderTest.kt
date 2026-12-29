// Copyright (C) 2026 Advanced Manager (Hamid Azizi)
// SPDX-License-Identifier: GPL-3.0-only

package com.wisso.wizefiles.feature.filebrowser

import com.wisso.wizefiles.core.files.model.loadFileItem
import com.wisso.wizefiles.storage.path.LocalAppPath
import com.wisso.wizefiles.storage.path.toAppPathOrNull
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Regression test: category folders whose names contain spaces or non-ASCII
 * (Persian) characters must survive counting and folder-item construction for
 * every category (movies, music, images, archives, documents), not just empty
 * ASCII names like "Movies" or "DCIM".
 */
@RunWith(RobolectricTestRunner::class)
class MediaCategoryPersianFolderTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("media-category").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun folderWithFile(dirName: String, fileName: String): File {
        val dir = File(root, dirName)
        assertTrue(dir.mkdirs())
        assertTrue(File(dir, fileName).createNewFile())
        return dir
    }

    @Test
    fun `direct counts keep spaced Persian folders for every category`() {
        val cases = listOf(
            Triple("فیلم های من", "clip.mp4", MediaKinds.videoExts),
            Triple("موسیقی من", "song.mp3", MediaKinds.audioExts),
            Triple("عکس های من", "photo.jpg", MediaKinds.imageExts),
            Triple("آرشیو من", "backup.zip", MediaKinds.archiveExts),
            Triple("اسناد من", "book.pdf", MediaKinds.docExts)
        )
        for ((dirName, fileName, exts) in cases) {
            val dir = folderWithFile(dirName, fileName)
            val counts = MediaFolderHelper.directFolderCounts(listOf(root), listOf(dirName), exts)
            assertEquals(dir.absolutePath, counts.keys.single())
            assertEquals(1, counts.getValue(dir.absolutePath))
            // Category folder items are built straight from the folder path.
            val item = LocalAppPath(File(dir.absolutePath)).loadFileItem()
            assertEquals(dirName, item.path.name)
            assertTrue(item.attributes.isDirectory)
        }
    }

    @Test
    fun `plain spaced Persian paths survive string to app path conversion`() {
        val path = File(root, "پوشه فارسی با فاصله").absolutePath
        val appPath = path.toAppPathOrNull()
        assertTrue(appPath is LocalAppPath)
        assertEquals(path, (appPath as LocalAppPath).file.path)
    }
}
