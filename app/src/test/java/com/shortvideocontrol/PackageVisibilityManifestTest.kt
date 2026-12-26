package com.shortvideocontrol

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageVisibilityManifestTest {

    @Test
    fun `shortcut targets are declared as visible packages`() {
        val manifest = sequenceOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull(File::isFile) ?: error("AndroidManifest.xml not found")
        val document = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
            .newDocumentBuilder()
            .parse(manifest)
        val namespace = "http://schemas.android.com/apk/res/android"
        val packages = (0 until document.getElementsByTagName("queries").length)
            .flatMap { index ->
                val queries = document.getElementsByTagName("queries").item(index)
                (0 until queries.childNodes.length).mapNotNull { childIndex ->
                    val child = queries.childNodes.item(childIndex)
                    child.takeIf { it.nodeName == "package" }
                        ?.attributes
                        ?.getNamedItemNS(namespace, "name")
                        ?.nodeValue
                }
            }
            .toSet()

        assertTrue(
            packages.containsAll(
                setOf(
                    "com.ss.android.ugc.aweme",
                    "com.ss.android.ugc.aweme.lite",
                    "tv.danmaku.bili",
                    "com.smile.gifmaker",
                    "com.kuaishou.nebula",
                    "com.xingin.xhs",
                )
            )
        )
    }
}
