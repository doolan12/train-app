package com.doolan.train.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdateTest {

    @Test
    fun readsTheLatestRelease() {
        val reply = """
            {"tag_name":"build-43","name":"Forge build 43",
             "body":"Routes: retry for a closer distance\n\nCo-Authored-By: Claude <noreply@anthropic.com>\nClaude-Session: https://x",
             "assets":[{"name":"notes.txt","browser_download_url":"https://github.com/a/b/notes.txt"},
                       {"name":"forge-43.apk","browser_download_url":"https://github.com/doolan12/train-app/releases/download/build-43/forge-43.apk"}]}
        """.trimIndent()
        val r = AppUpdate.parseLatest(reply)!!
        assertEquals(43, r.build)
        assertEquals("https://github.com/doolan12/train-app/releases/download/build-43/forge-43.apk", r.apkUrl)
        assertEquals("Routes: retry for a closer distance", r.notes)
    }

    @Test
    fun noNotesIsFine() {
        val r = AppUpdate.parseLatest(
            """{"tag_name":"build-7","body":"","assets":[{"browser_download_url":"https://x/forge-7.apk"}]}""",
        )!!
        assertEquals(7, r.build)
        assertNull(r.notes)
    }

    @Test
    fun unreadableRepliesGiveNothing() {
        assertNull(AppUpdate.parseLatest("not json"))
        assertNull(AppUpdate.parseLatest("""{"message":"Not Found"}"""))
        assertNull(AppUpdate.parseLatest("""{"tag_name":"build-7","assets":[]}"""))
    }
}
