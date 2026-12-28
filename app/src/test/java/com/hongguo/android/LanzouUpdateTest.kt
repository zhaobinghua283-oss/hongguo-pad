package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vectors captured from real Lanzou share pages on 2026-12-28 (desktop Chrome UA). */
class LanzouUpdateTest {
    @Test fun acwChallengeMatchesLanzouReferenceImplementation() {
        assertEquals(
            "6b31cadcdfa0b6220bbc76de48e36c3fe9343bf9",
            AcwChallenge.solveArg("B0BFEA3DFD98D75DC72882410064355ED3BC8C7D"),
        )
        assertEquals(
            "6b31cd48c2ab695a516d58c2fa863d13c3ece36a",
            AcwChallenge.solveArg("256347112C817C5AE929A5C1559C34E8DEBF0850"),
        )
        assertEquals(
            "6b31cadcdfa0b6220bbc76de48e36c3fe9343bf9",
            AcwChallenge.solve("<html><script>var arg1='B0BFEA3DFD98D75DC72882410064355ED3BC8C7D';(function(){})()</script></html>"),
        )
        assertNull(AcwChallenge.solve("<html>no challenge here</html>"))
        assertEquals("", AcwChallenge.solveArg("not-hex"))
    }

    @Test fun shareUrlMustBeHttpsLanzouShareLink() {
        listOf(
            "https://wwanm.lanzouq.com/iQVWW4l0cqsh",
            "https://abc.lanzouy.com/i1234567890",
            "https://abc.lanzoui.com/i1234567890/",
            "https://abc.lanzoux.com/i1234567890",
        ).forEach { assertEquals(it, LanzouShare.validateShareUrl(it).toString()) }

        listOf(
            "http://wwanm.lanzouq.com/iQVWW4l0cqsh",
            "https://wwanm.lanzouq.com.evil.example/iQVWW4l0cqsh",
            "https://evil.example/iQVWW4l0cqsh",
            "https://wwanm.lanzouq.com/",
            "https://wwanm.lanzouq.com/ab",
            "https://wwanm.lanzouq.com/iQVWW4l0cqsh/extra",
            "https://user@wwanm.lanzouq.com/iQVWW4l0cqsh",
            "https://wwanm.lanzouq.com:8443/iQVWW4l0cqsh",
            "https://wwanm.lanzouq.com/iQVWW4l0cqsh#x",
            "ftp://wwanm.lanzouq.com/iQVWW4l0cqsh",
        ).forEach { url ->
            try {
                LanzouShare.validateShareUrl(url)
                throw AssertionError("must reject $url")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
        assertTrue(LanzouShare.isShareHost("developer4.lanrar.com") == false)
        assertTrue(LanzouShare.isShareHost("wwanm.lanzouq.com"))
    }

    @Test fun desktopSharePageYieldsIframePathAndRejectsForeignTargets() {
        val desktop = """<div class="ifr"><iframe class="ifr2" name="1798425192" src="/fn?UjQCaFs1VzBUOwBlUzMBNgFiDzkAaAYiAHNVblU4VmAAOVA_aXjcPaQFiCmoCYFFiBnpVJwM5UzMKflA_aXGcHaFI5AjBbf1c_bVDcAAVM0AUgBfQ9jACwGcgBuVSNVNFZnACZQbl5wDwQBLwomAidRYgZh" frameborder="0" scrolling="no"></iframe></div>"""
        val path = LanzouPages.iframePath(desktop)
        assertNotNull(path)
        assertTrue(path!!.startsWith("/fn?UjQCaFs1"))
        assertNull(LanzouPages.iframePath("""<iframe src="//evil.example/fn"></iframe>"""))
        assertNull(LanzouPages.iframePath("""<iframe src="https://evil.example/fn"></iframe>"""))
        assertNull(LanzouPages.iframePath("<html>no frame</html>"))
    }

    @Test fun iframePageYieldsTicketFields() {
        val html = """
            <script>
            var down_3 = '&toolsdown';
            var wp_sign = 'AWdaZFprUmMCCwo1BDRWagRtU2VVMwIzADNXZwVgBjQCNVEgCiMFbAhvA2IEaQY_aVjgFMl81AjEHM1dk';
            var ajaxdata = '5W3H';
            var kdns =1;
            var kdns = 0;
            </script>
            <form action="/ajaxfiles.php?file=339346937"></form>
        """.trimIndent()
        val ticket = LanzouPages.parseTicket(html)
        assertNotNull(ticket)
        assertEquals("339346937", ticket!!.fileId)
        assertEquals("5W3H", ticket.ajaxData)
        assertEquals("1", ticket.kdns)
        assertEquals("&toolsdown", ticket.down3)
        assertTrue(ticket.wpSign.startsWith("AWdaZFprUmMC"))
        assertNull(LanzouPages.parseTicket("<html>changed</html>"))
    }

    @Test fun ajaxReplyYieldsNodeUrlAndFailuresAreRejected() {
        val body = """{"zt":1,"dom":"https:\/\/developer4.lanrar.com","url":"?VDICPFtqVGVVXFFpBTBUOFZpAztSagZxVT0AK1d7B2cFYVYsXTFQKlE0Vi5UMlxzBzxTJgI2UHxVKFs0BytafVQyAjxbalRlVVxRbgU1VGhWPwM1UjQGN1VmADBXMgc1BTJWJ11mUHdROlYx"}"""
        val direct = LanzouPages.parseAjax(body)
        assertNotNull(direct)
        assertEquals("https://developer4.lanrar.com", direct!!.dom)
        assertTrue(direct.url.startsWith("?VDICPFtqVGVV"))
        assertNull(LanzouPages.parseAjax("""{"zt":0,"info":"来晚啦...","dom":"","url":""}"""))
        assertNull(LanzouPages.parseAjax("<html>not json</html>"))
        assertNull(LanzouPages.parseAjax("""{"zt":1,"dom":"","url":"x"}"""))
    }

    @Test fun sharePageErrorsBecomeActionableChineseMessages() {
        assertTrue(LanzouPages.errorMessage("<div>非会员无法分享</div>")!!.contains("GitHub"))
        assertTrue(LanzouPages.errorMessage("<div>文件不存在，或已取消分享</div>")!!.contains("失效"))
        assertTrue(LanzouPages.errorMessage("<div>请输入提取码</div>")!!.contains("提取码"))
        assertNull(LanzouPages.errorMessage("<div>正常分享页</div>"))
    }
}
