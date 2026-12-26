package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppUpdateChecker
import com.example.data.AppUpdateState
import com.example.data.BillingCdrClient
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Dial Sip`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Dial Sip", context.getString(R.string.app_name))
    }

    @Test
    fun `BillingCdrClient parses live balance JSON and plain text responses`() {
        val jsonRes = BillingCdrClient.parseBalanceResponse(
            """{"data":{"balance":"142.50","currency":"BDT"}}"""
        )
        assertNotNull(jsonRes)
        assertEquals("142.50", jsonRes!!.first)
        assertEquals("BDT", jsonRes.second)

        val plainRes = BillingCdrClient.parseBalanceResponse("USD 19.75")
        assertNotNull(plainRes)
        assertEquals("19.75", plainRes!!.first)
        assertEquals("USD", plainRes.second)

        val htmlPortal = BillingCdrClient.parseBalanceResponse(
            """<!DOCTYPE html><html><head><meta name="viewport" content="initial-scale=1.0"></head><body>Welcome</body></html>"""
        )
        assertNull(htmlPortal)
    }

    @Test
    fun `BillingCdrClient parses remote CDR JSON array`() {
        val raw = """
            {"cdrs":[{"call_id":"abc123","src":"1001","dst":"01700000000","duration":75,"billsec":62,"disposition":"ANSWERED","codec":"PCMU","cost":"1.20","calldate":"2026-12-26 10:00:00"}]}
        """.trimIndent()
        val records = BillingCdrClient.parseCdrJson(raw, localUser = "1001")
        assertEquals(1, records.size)
        assertEquals("1001", records[0].source)
        assertEquals("01700000000", records[0].destination)
        assertEquals(62, records[0].billSec)
        assertEquals("ANSWERED", records[0].disposition)
        assertEquals("OUTGOING", records[0].direction)
        assertEquals("1.20", records[0].costText)
    }

    @Test
    fun `BillingCdrClient estimates talk time from balance and rate`() {
        val est = BillingCdrClient.estimateTalkTime("19.57", 0.30)
        assertEquals("≈ 65 min 14 sec", est)
    }

    @Test
    fun `AppUpdateChecker parses GitHub Release JSON and selects APK asset`() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "name": "Dial Sip v1.2.0",
              "body": "Bug fixes and faster reconnect.",
              "draft": false,
              "html_url": "https://github.com/mdraihan26/Dial-Sip/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "DialSip-v1.2.0.apk",
                  "browser_download_url": "https://github.com/mdraihan26/Dial-Sip/releases/download/v1.2.0/DialSip-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()

        val newer = AppUpdateChecker.parseLatestReleaseJson(json, currentVersion = "1.1")
        assertTrue(newer is AppUpdateState.UpdateAvailable)
        val info = (newer as AppUpdateState.UpdateAvailable).info
        assertEquals("1.1", info.currentVersion)
        assertEquals("1.2.0", info.latestVersion)
        assertEquals(
            "https://github.com/mdraihan26/Dial-Sip/releases/download/v1.2.0/DialSip-v1.2.0.apk",
            info.downloadUrl
        )

        val same = AppUpdateChecker.parseLatestReleaseJson(json, currentVersion = "1.2.0")
        assertTrue(same is AppUpdateState.UpToDate)
    }

    @Test
    fun `PortalSyncHelper migrates raw SIP IP URLs to amarip_net`() {
        assertEquals("amarip.net", com.example.data.PortalSyncHelper.defaultPortalHost("103.170.231.10"))
        assertEquals("amarip.net", com.example.data.PortalSyncHelper.defaultPortalHost("sip.amarip.net"))

        val legacy = com.example.sip.SipAccountConfig(
            username = "09649281739",
            domain = "103.170.231.10",
            balanceApiUrl = "https://103.170.231.10",
            cdrApiUrl = "https://103.170.231.10",
            rechargeUrl = "https://103.170.231.10/#recharge"
        )
        val migrated = com.example.data.PortalSyncHelper.normalizePortalUrls(legacy)
        assertEquals("https://amarip.net", migrated.balanceApiUrl)
        assertEquals("https://amarip.net", migrated.cdrApiUrl)
        assertEquals("https://amarip.net/#recharge", migrated.rechargeUrl)
        assertEquals("amarip.net", com.example.data.PortalSyncHelper.portalHostFromConfig(migrated))
    }

    @Test
    fun `PortalSyncHelper parses WebView bridge payload with balance and CDR rows`() {
        val bridgeJson = """
            {
              "apiPayloads": [],
              "bodyText": "Bangla Call Active ৳19.57 ≈ 65 min 14 sec",
              "tableRows": [
                ["DATE", "CALLER", "CALLEE", "DURATION", "COST", "STATUS"],
                ["27/12/2026, 01:55:08", "+8801742685319", "09649281739", "00:15", "৳0.0750", "ANSWERED"]
              ],
              "hasPasswordField": false
            }
        """.trimIndent()
        val snap = com.example.data.PortalSyncHelper.parsePortalBridgePayload(bridgeJson, localUser = "09649281739")
        assertEquals("19.57", snap.balanceAmount)
        assertEquals("৳", snap.currency)
        assertEquals(1, snap.cdrs.size)
        assertEquals("+8801742685319", snap.cdrs[0].source)
        assertEquals(15, snap.cdrs[0].billSec)
        assertEquals("ANSWERED", snap.cdrs[0].disposition)
    }

    @Test
    fun `PreferencesRepository persists Google Phone settings and Calling Card entries`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = com.example.data.PreferencesRepository(context)
        repo.setDialpadTonesEnabled(true)
        repo.setFilterSpamCalls(true)
        repo.setIncomingCallGesture(com.example.data.IncomingCallGesture.SINGLE_TAP)
        repo.setFlipToSilence(true)
        repo.setCallerIdAnnouncement(com.example.data.CallerIdAnnouncementMode.HEADSET_ONLY)
        repo.setTtyMode(com.example.data.TtyMode.FULL)
        repo.setHearingAidsEnabled(true)
        repo.setRttCallEnabled(true)
        repo.setNoiseReductionEnabled(false)
        repo.setDisplayOptions(sortByFirstName = false, firstNameFirst = false)
        repo.saveContactCallingCard(
            com.example.data.ContactCallingCard(
                number = "01742685319",
                displayName = "Raihan",
                photoUri = "file:///data/user/0/com.example/files/calling_cards/test.jpg"
            )
        )
        repo.setContactRingtone("01742685319", "content://settings/system/ringtone", "Zen")

        val loaded = repo.preferences.first()
        assertEquals(true, loaded.dialpadTonesEnabled)
        assertEquals(true, loaded.filterSpamCalls)
        assertEquals(com.example.data.IncomingCallGesture.SINGLE_TAP, loaded.incomingCallGesture)
        assertEquals(true, loaded.flipToSilenceEnabled)
        assertEquals(com.example.data.CallerIdAnnouncementMode.HEADSET_ONLY, loaded.callerIdAnnouncement)
        assertEquals(com.example.data.TtyMode.FULL, loaded.ttyMode)
        assertEquals(true, loaded.hearingAidsEnabled)
        assertEquals(true, loaded.rttCallEnabled)
        assertEquals(false, loaded.noiseReductionEnabled)
        assertEquals(false, loaded.sortByFirstName)
        assertEquals(false, loaded.nameFormatFirstNameFirst)
        assertEquals("Raihan", loaded.contactCallingCards["01742685319"]?.displayName)
        assertEquals("Zen", loaded.contactRingtones["01742685319"]?.second)
    }
}
