package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.feature.sources.nas.CertPins
import com.iwankurnia.music.feature.sources.nas.DavEntry
import com.iwankurnia.music.feature.sources.nas.DigestAuth
import com.iwankurnia.music.feature.sources.nas.HostKeyDecision
import com.iwankurnia.music.feature.sources.nas.PropfindParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.security.MessageDigest

class TrustAndDavTest {
    @Test fun `host keys pinned in Files must match exactly`() {
        val fp = "SHA256:k3VtQ1lNqW0x9QwA"
        assertTrue(HostKeyDecision.decide(fp, "SHA256:k3VtQ1lNqW0x9QwA") is HostKeyDecision.Result.Match)
        assertTrue(HostKeyDecision.decide(fp, "k3VtQ1lNqW0x9QwA=") is HostKeyDecision.Result.Match)
        assertTrue(HostKeyDecision.decide(fp, "SHA256:K3VtQ1lNqW0x9QwA") is HostKeyDecision.Result.Mismatch)
        assertTrue(HostKeyDecision.decide("", fp) is HostKeyDecision.Result.FirstUse)
        assertTrue(HostKeyDecision.decide(null, fp) is HostKeyDecision.Result.FirstUse)
    }

    @Test fun `certificate pins compare the sha-256 in any spelling`() {
        val der = "a certificate".toByteArray()
        val hex = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }
        assertTrue(CertPins.matches(der, hex))
        assertTrue(CertPins.matches(der, hex.uppercase().chunked(2).joinToString(":")))
        assertFalse(CertPins.matches("another".toByteArray(), hex))
        assertFalse(CertPins.matches(der, ""))
    }

    @Test fun `digest sign-in matches the RFC 2617 example`() {
        val h = DigestAuth.header(
            mapOf("realm" to "testrealm@host.com", "nonce" to "dcd98b7102dd2f0e8b11d0f600bfb0c093", "qop" to "auth,auth-int", "opaque" to "5ccc069c403ebaf9f0171e9517f40e41"),
            "Mufasa", "Circle Of Life", "GET", "/dir/index.html", 1, "0a4f113b",
        )
        assertTrue(h, h.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertTrue(h.contains("nc=00000001"))
    }

    private val multistatus = """<?xml version="1.0" encoding="utf-8"?>
        <d:multistatus xmlns:d="DAV:">
          <d:response><d:href>/dav/Music/</d:href>
            <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
          </d:response>
          <d:response><d:href>/dav/Music/Kite%20Radio/</d:href>
            <d:propstat><d:prop><d:displayname>Kite Radio</d:displayname><d:resourcetype><d:collection/></d:resourcetype>
              <d:getlastmodified>Tue, 15 Nov 1994 12:45:26 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
          </d:response>
          <d:response><d:href>https://nas.local/dav/Music/J%C3%B3ga.flac</d:href>
            <d:propstat><d:prop><d:getcontentlength>31415926</d:getcontentlength><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
            <d:propstat><d:prop><d:displayname/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
          </d:response>
        </d:multistatus>"""

    @Test fun `propfind replies list the children with sizes and names`() {
        val entries = PropfindParser.parse(multistatus.byteInputStream(), KXmlParser())
        assertEquals(3, entries.size)
        val kids = PropfindParser.children("/dav/Music", entries)
        assertEquals(listOf("Kite Radio", "Jóga.flac"), kids.map { it.name })
        assertTrue(kids[0].isCollection)
        assertEquals(784_903_526_000L, kids[0].modified)
        assertEquals(31_415_926L, kids[1].length)
        assertFalse(kids[1].isCollection)
    }

    @Test fun `href paths decode and drop the host`() {
        assertEquals("/dav/a b", PropfindParser.hrefPath("https://h/dav/a%20b/"))
        assertEquals("/dav/a+b", PropfindParser.hrefPath("/dav/a+b?x=1"))
        assertEquals(listOf<DavEntry>(), PropfindParser.children("/dav", listOf(DavEntry("/dav/", null, 0, 0, true))))
    }
}
