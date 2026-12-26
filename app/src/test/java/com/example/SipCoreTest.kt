package com.example

import com.example.data.AppUpdateChecker
import com.example.sip.G711Codec
import com.example.sip.SdpHelper
import com.example.sip.SipCodec
import com.example.sip.SipDigestAuth
import com.example.sip.SipErrorMapper
import com.example.sip.SipLogger
import com.example.sip.SipMessage
import com.example.sip.T9Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SipCoreTest {

    @Test
    fun `parse SIP 401 response with compact headers and Digest challenge`() {
        val raw = buildString {
            append("SIP/2.0 401 Unauthorized\r\n")
            append("v: SIP/2.0/UDP 10.0.0.2:5060;branch=z9hG4bKabc\r\n")
            append("f: <sip:1001@amarip.net>;tag=tag1\r\n")
            append("t: <sip:1001@amarip.net>;tag=srv9\r\n")
            append("i: callid-123@10.0.0.2\r\n")
            append("CSeq: 2 REGISTER\r\n")
            append("WWW-Authenticate: Digest realm=\"amarip.net\", nonce=\"xyz789\", qop=\"auth\", algorithm=MD5\r\n")
            append("l: 0\r\n\r\n")
        }
        val msg = SipMessage.parse(raw)
        assertNotNull(msg)
        assertTrue(msg!!.isResponse)
        assertEquals(401, msg.statusCode)
        assertEquals("callid-123@10.0.0.2", msg.callId)
        assertEquals("REGISTER", msg.cSeqMethod)
        assertEquals("srv9", SipMessage.extractTag(msg.to))

        val challenge = SipDigestAuth.parseChallenge(msg)
        assertNotNull(challenge)
        assertEquals("amarip.net", challenge!!.realm)
        val (hdrName, hdrVal) = SipDigestAuth.buildAuthorizationHeader(
            challenge = challenge,
            username = "1001",
            password = "secret-password",
            method = "REGISTER",
            uri = "sip:amarip.net",
            ncValue = 1,
            cnonceValue = "abcdef"
        )
        assertEquals("Authorization", hdrName)
        assertTrue(hdrVal.contains("qop=auth"))
        assertTrue(hdrVal.contains("nc=00000001"))
        assertFalse(hdrVal.contains("secret-password"))
    }

    @Test
    fun `SDP builder and parser negotiate G711 codec and hold direction`() {
        val sdp = SdpHelper.buildAudioSdp(
            localIp = "192.168.1.10",
            localRtpPort = 40000,
            codecs = listOf(SipCodec.PCMA, SipCodec.PCMU),
            hold = true
        )
        val media = SdpHelper.parseRemoteMedia(sdp)
        assertNotNull(media)
        assertEquals("192.168.1.10", media!!.host)
        assertEquals(40000, media.port)
        assertEquals("sendonly", media.direction)
        assertEquals(101, media.dtmfPt)

        val chosen = SdpHelper.chooseNegotiatedCodec(media, listOf(SipCodec.PCMA, SipCodec.PCMU))
        assertEquals(SipCodec.PCMA, chosen)
    }

    @Test
    fun `G711 codec preserves waveform polarity and clamps conference mix`() {
        val input = shortArrayOf(0, 1000, -1000, 8000, -8000)
        val muEncoded = G711Codec.encodeMuLaw(input)
        val muDecoded = G711Codec.decodeMuLaw(muEncoded)
        assertEquals(input.size, muDecoded.size)
        assertTrue(muDecoded[3] > 7000)
        assertTrue(muDecoded[4] < -7000)

        val aEncoded = G711Codec.encodeALaw(input)
        val aDecoded = G711Codec.decodeALaw(aEncoded)
        assertTrue(aDecoded[3] > 7000)
        assertTrue(aDecoded[4] < -7000)

        val mixed = G711Codec.mixPcm(shortArrayOf(30000), shortArrayOf(10000))
        assertEquals(Short.MAX_VALUE, mixed[0])
    }

    @Test
    fun `T9 search matches contact name digits and phone numbers`() {
        assertTrue(T9Search.matches("724", "Raihan", "1002"))
        assertTrue(T9Search.matches("1002", "Raihan", "1002"))
        assertTrue(T9Search.matches("amar", "Amarip Support", "555"))
        assertFalse(T9Search.matches("999", "Raihan", "1002"))
    }

    @Test
    fun `SipLogger redacts passwords and authorization headers`() {
        val raw = "Authorization: Digest username=\"1001\", response=\"abc123\", password=mysecret"
        val redacted = SipLogger.redact(raw)
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("mysecret"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun `SIP error mapper covers required status codes`() {
        assertTrue(SipErrorMapper.describeStatusCode(408).contains("Timeout"))
        assertTrue(SipErrorMapper.describeStatusCode(480).contains("Unavailable"))
        assertTrue(SipErrorMapper.describeStatusCode(486).contains("Busy"))
        assertTrue(SipErrorMapper.describeStatusCode(503).contains("Service Unavailable"))
    }

    @Test
    fun `AppUpdateChecker compares semantic versions accurately`() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.1", "1.1.2"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.1.2", "v1.1.10"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.9.9", "2.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1", "1.1"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.0", "1.1"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.2", "1.1.9"))
    }

    @Test
    fun `parse Via received rport and IPv6 URI host formatting`() {
        val via = "SIP/2.0/UDP 192.168.0.105:49152;branch=z9hG4bKabc;received=103.170.231.50;rport=61432"
        assertEquals("103.170.231.50", SipMessage.extractViaReceived(via))
        assertEquals(61432, SipMessage.extractViaRport(via))
        assertEquals("192.168.0.105", SipMessage.formatHostForUri("192.168.0.105"))
        assertEquals("[2001:db8::1]", SipMessage.formatHostForUri("2001:db8::1"))
        assertEquals("[2001:db8::1]", SipMessage.formatHostForUri("[2001:db8::1]"))
    }

    @Test
    fun `parse stale Digest auth challenge`() {
        val raw = buildString {
            append("SIP/2.0 401 Unauthorized\r\n")
            append("CSeq: 5 REGISTER\r\n")
            append("WWW-Authenticate: Digest realm=\"103.170.231.10\", nonce=\"freshnonce\", stale=true, algorithm=MD5\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
        val msg = SipMessage.parse(raw)!!
        val challenge = SipDigestAuth.parseChallenge(msg)!!
        assertTrue(challenge.stale)
        assertEquals("103.170.231.10", challenge.realm)
        assertEquals("freshnonce", challenge.nonce)
    }

    @Test
    fun `declined call builds standard 486 Busy Here with Q850 cause 17 headers`() {
        val session = com.example.sip.SipCallSession(
            callId = "busy-call-99@amarip.net",
            remoteUri = "sip:01700000000@amarip.net",
            remoteNumber = "01700000000",
            remoteDisplayName = "Caller",
            direction = com.example.sip.SipCallDirection.INCOMING,
            state = com.example.sip.SipCallState.INCOMING_RINGING,
            localTag = "loc123",
            inviteCSeq = 102,
            inviteFromHeader = "<sip:01700000000@amarip.net>;tag=rem9",
            inviteToHeader = "<sip:09649281739@amarip.net>",
            inviteViaHeaders = listOf("SIP/2.0/UDP 103.170.231.10:5060;branch=z9hG4bKbusy")
        )
        val raw = com.example.sip.SipEngine.buildSessionResponse(
            call = session,
            code = 486,
            reason = "Busy Here",
            extraHeaders = com.example.sip.SipEngine.BUSY_REASON_HEADERS
        )
        assertTrue(raw.startsWith("SIP/2.0 486 Busy Here\r\n"))
        assertTrue(raw.contains("Reason: Q.850;cause=17;text=\"User busy\""))
        assertTrue(raw.contains("X-Asterisk-HangupCauseCode: 17"))
        val parsed = SipMessage.parse(raw)!!
        assertEquals(486, parsed.statusCode)
        assertEquals("Busy Here", parsed.reasonPhrase)
        assertEquals("102 INVITE", parsed.cSeqRaw)
        assertTrue(parsed.to.contains("tag=loc123"))
    }

    @Test
    fun `SipErrorMapper resolves all 3 bilingual carrier announcements accurately`() {
        val anotherCall = com.example.sip.SipErrorMapper.resolveCarrierAnnouncement(
            code = 486,
            reason = "Busy Here",
            reasonHeaders = "SIP;cause=486;text=\"Currently on another call\""
        )
        assertEquals(com.example.sip.CarrierAnnouncement.ON_ANOTHER_CALL, anotherCall)
        assertEquals(com.example.sip.CarrierAnnouncement.ON_ANOTHER_CALL, com.example.sip.SipErrorMapper.resolveCarrierAnnouncement(182, "Queued"))
        assertTrue(anotherCall!!.bnText.contains("অন্য একটি কলে কথা বলছেন"))
        assertEquals("Sorry, the number you have dialed is currently on another call.", anotherCall.enText)

        val busyNow = com.example.sip.SipErrorMapper.resolveCarrierAnnouncement(486, "Busy Here")
        assertEquals(com.example.sip.CarrierAnnouncement.BUSY_NOW, busyNow)
        assertTrue(busyNow!!.bnText.contains("ব্যস্ত আছেন"))
        assertEquals("Sorry, the number you have dialed is busy now.", busyNow.enText)

        val switchedOff = com.example.sip.SipErrorMapper.resolveCarrierAnnouncement(480, "Temporarily Unavailable")
        assertEquals(com.example.sip.CarrierAnnouncement.SWITCHED_OFF, switchedOff)
        assertEquals(com.example.sip.CarrierAnnouncement.SWITCHED_OFF, com.example.sip.SipErrorMapper.resolveCarrierAnnouncement(404, "Not Found"))
        assertTrue(switchedOff!!.bnText.contains("বন্ধ রয়েছে"))
        assertEquals("Sorry, the number you are trying to reach is currently switched off.", switchedOff.enText)
    }

    @Test
    fun `incoming 180 Ringing response includes Contact and Allow headers for CANCEL routing`() {
        val session = com.example.sip.SipCallSession(
            callId = "ring-call-101@amarip.net",
            remoteUri = "sip:01700000000@amarip.net",
            remoteNumber = "01700000000",
            remoteDisplayName = "Caller",
            direction = com.example.sip.SipCallDirection.INCOMING,
            state = com.example.sip.SipCallState.INCOMING_RINGING,
            localTag = "loc999",
            inviteCSeq = 1,
            inviteFromHeader = "<sip:01700000000@amarip.net>;tag=rem1",
            inviteToHeader = "<sip:09649281739@amarip.net>",
            inviteViaHeaders = listOf("SIP/2.0/UDP 103.170.231.10:5060;branch=z9hG4bKring")
        )
        val raw = com.example.sip.SipEngine.buildSessionResponse(
            call = session,
            code = 180,
            reason = "Ringing",
            contactUri = "<sip:09649281739@103.170.231.50:5060;transport=udp>"
        )
        assertTrue(raw.startsWith("SIP/2.0 180 Ringing\r\n"))
        assertTrue(raw.contains("Contact: <sip:09649281739@103.170.231.50:5060;transport=udp>"))
        assertTrue(raw.contains("Allow: INVITE, ACK, CANCEL, BYE"))
    }

    @Test
    fun `incoming waiting and switched-off responses build standard SIP status and Reason headers`() {
        val session = com.example.sip.SipCallSession(
            callId = "wait-off-call@amarip.net",
            remoteUri = "sip:01700000000@amarip.net",
            remoteNumber = "01700000000",
            remoteDisplayName = "Caller",
            direction = com.example.sip.SipCallDirection.INCOMING,
            state = com.example.sip.SipCallState.INCOMING_RINGING,
            localTag = "loc777",
            inviteCSeq = 4,
            inviteFromHeader = "<sip:01700000000@amarip.net>;tag=rem4",
            inviteToHeader = "<sip:09649281739@amarip.net>",
            inviteViaHeaders = listOf("SIP/2.0/UDP 103.170.231.10:5060;branch=z9hG4bKwait")
        )
        val waitingRaw = com.example.sip.SipEngine.buildSessionResponse(
            call = session,
            code = 182,
            reason = "Queued",
            extraHeaders = com.example.sip.SipEngine.ON_ANOTHER_CALL_REASON_HEADERS + listOf(
                "Alert-Info" to "<urn:alert:service:call-waiting>"
            )
        )
        assertTrue(waitingRaw.startsWith("SIP/2.0 182 Queued\r\n"))
        assertTrue(waitingRaw.contains("Reason: SIP;cause=182;text=\"Currently on another call\""))
        assertTrue(waitingRaw.contains("Alert-Info: <urn:alert:service:call-waiting>"))

        val switchedOffRaw = com.example.sip.SipEngine.buildSessionResponse(
            call = session,
            code = 480,
            reason = "Temporarily Unavailable",
            extraHeaders = com.example.sip.SipEngine.SWITCHED_OFF_REASON_HEADERS
        )
        assertTrue(switchedOffRaw.startsWith("SIP/2.0 480 Temporarily Unavailable\r\n"))
        assertTrue(switchedOffRaw.contains("Reason: Q.850;cause=20;text=\"Subscriber absent\""))
        assertTrue(switchedOffRaw.contains("X-Asterisk-HangupCauseCode: 20"))
    }
}
