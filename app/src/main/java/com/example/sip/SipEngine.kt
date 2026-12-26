package com.example.sip

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

sealed class CallEvent {
    data class IncomingCall(val session: SipCallSession) : CallEvent()
    data class CallWaiting(val session: SipCallSession) : CallEvent()
    data class CallStateChanged(val session: SipCallSession) : CallEvent()
    data class CallEnded(
        val session: SipCallSession,
        val outcome: String, // "INCOMING", "OUTGOING", "MISSED", "REJECTED"
        val durationSec: Int,
        val reason: String,
        val carrierAnnouncement: CarrierAnnouncement? = null
    ) : CallEvent()
    data class CarrierNotice(val announcement: CarrierAnnouncement) : CallEvent()
    data class ToastMessage(val message: String) : CallEvent()
}

/**
 * Real RFC 3261 SIP User Agent & Call Controller.
 * Strictly honest: only reports RegistrationPhase.REGISTERED after a real 200 OK from the SIP server.
 */
class SipEngine(
    private val isBlockedCheck: (String) -> Boolean = { false },
    private val isSpamCheck: (String) -> Boolean = { false },
    private val resolveContactName: (String) -> String? = { null },
    private val isSpamFilterCheck: (String) -> Boolean = { false },
    private val noiseReductionProvider: () -> Boolean = { true }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cseqGen = AtomicInteger(1)
    private val callStateMutex = Mutex()
    private val seenIncomingCallIds = ConcurrentHashMap.newKeySet<String>()
    private val recentlyRejectedCallResponses = ConcurrentHashMap<String, Pair<Long, SipCallSession>>()
    private val recentlyCancelledCallIds = ConcurrentHashMap<String, Pair<Long, SipCallSession?>>()
    private var incomingRingTimeoutJob: Job? = null

    private var currentConfig: SipAccountConfig = SipAccountConfig()
    private var currentNetworkTier: NetworkTier = NetworkTier.WIFI
    @Volatile
    private var transportClient: SipTransportClient? = null
    private val connectAttemptGen = AtomicLong(0L)
    private var connectJob: Job? = null
    private var keepAliveJob: Job? = null
    private var refreshJob: Job? = null
    private var reconnectJob: Job? = null
    private var optionsSentAtMs: Long = 0L
    private var registerCallId: String = SipMessage.generateToken(10)
    private var registerTag: String = SipMessage.generateToken(6)
    private var registerAuthAttempted = false
    private var registerAuthRetryCount = 0
    private var registerPublicIp: String? = null
    private var registerPublicPort: Int? = null
    private var inviteAuthAttempted = false
    private var registerTimeoutJob: Job? = null

    private val primaryRtp = RtpAudioEngine { sent, recv, jitter ->
        _activeCall.update { call ->
            if (call != null && call.isLive) {
                call.copy(packetsSent = sent, packetsReceived = recv, jitterMs = jitter)
            } else call
        }
    }

    private val _registrationState = MutableStateFlow(SipRegistrationState())
    val registrationState: StateFlow<SipRegistrationState> = _registrationState.asStateFlow()

    private val _activeCall = MutableStateFlow<SipCallSession?>(null)
    val activeCall: StateFlow<SipCallSession?> = _activeCall.asStateFlow()

    private val _waitingCall = MutableStateFlow<SipCallSession?>(null)
    val waitingCall: StateFlow<SipCallSession?> = _waitingCall.asStateFlow()

    private val _networkTier = MutableStateFlow(NetworkTier.WIFI)
    val networkTier: StateFlow<NetworkTier> = _networkTier.asStateFlow()

    private val _events = MutableSharedFlow<CallEvent>(extraBufferCapacity = 24)
    val events: SharedFlow<CallEvent> = _events.asSharedFlow()

    @Volatile
    private var manualDisconnect = false
    @Volatile
    private var activeTransport: SipTransport = SipTransport.UDP
    private var lastSuccessfulTransport: SipTransport? = null
    private val attemptedTransports = mutableSetOf<SipTransport>()
    private val transportFailureReasons = mutableListOf<String>()
    private var reconnectAttempt = 0
    private var lastRegisteredEndpoint = ""
    private var lastConfiguredHostPort = ""

    fun updateNetworkTier(tier: NetworkTier, networkChanged: Boolean = false) {
        val prev = currentNetworkTier
        currentNetworkTier = tier
        _networkTier.value = tier
        SipLogger.info("NET", "Network tier: ${tier.label} (changed=$networkChanged)")
        if (tier == NetworkTier.NONE) {
            connectAttemptGen.incrementAndGet()
            connectJob?.cancel()
            connectJob = null
            reconnectJob?.cancel()
            reconnectJob = null
            cancelKeepAliveAndRefresh()
            val oldClient = transportClient
            transportClient = null
            oldClient?.disconnect()
            setRegistrationOffline("No internet connection — waiting to reconnect")
            return
        }
        if (manualDisconnect || !currentConfig.isConfigured) return
        if (_registrationState.value.phase == RegistrationPhase.AUTH_FAILED) return
        if (networkChanged || prev == NetworkTier.NONE) {
            reconnectAttempt = 0
            attemptedTransports.clear()
            transportFailureReasons.clear()
            scheduleReconnect(delayMs = 600L, reason = "Network changed to ${tier.label}")
        } else if (transportClient?.isConnected != true && connectJob?.isActive != true && reconnectJob?.isActive != true) {
            scheduleReconnect(reason = "Transport offline on ${tier.label}")
        }
    }

    fun applyAccountAndRegister(config: SipAccountConfig, forceReconnect: Boolean = false) {
        currentConfig = config
        if (!config.isConfigured) {
            manualDisconnect = true
            lastConfiguredHostPort = ""
            lastSuccessfulTransport = null
            disconnectInternal(RegistrationPhase.UNCONFIGURED, "Add a SIP account to go online")
            return
        }

        val hostPort = "${config.effectiveHost}:${config.effectivePort}"
        if (hostPort != lastConfiguredHostPort) {
            lastConfiguredHostPort = hostPort
            lastSuccessfulTransport = null
        }

        val resolvedTransport = if (config.transport == SipTransport.AUTO) {
            lastSuccessfulTransport ?: activeTransport
        } else {
            config.transport
        }
        val targetEndpoint = "$hostPort/${resolvedTransport.sipValue}"
        if (!forceReconnect && _registrationState.value.isOnline && targetEndpoint == lastRegisteredEndpoint && transportClient?.isConnected == true) {
            SipLogger.info("SIP", "Already registered on $targetEndpoint — skipping unnecessary reconnect")
            return
        }
        if (!forceReconnect && (connectJob?.isActive == true || _registrationState.value.phase == RegistrationPhase.CONNECTING) && transportClient?.isConnected == true) {
            SipLogger.info("SIP", "Registration already in progress on $targetEndpoint")
            return
        }

        manualDisconnect = false
        reconnectAttempt = 0
        attemptedTransports.clear()
        transportFailureReasons.clear()
        activeTransport = when (config.transport) {
            SipTransport.AUTO -> lastSuccessfulTransport ?: SipTransport.UDP
            else -> config.transport
        }
        connectAndRegister(config, activeTransport)
    }

    fun unregisterAndDisconnect() {
        manualDisconnect = true
        scope.launch {
            val client = transportClient
            if (client?.isConnected == true && _registrationState.value.isOnline) {
                sendRegister(client, expires = 0)
                delay(250)
            }
            disconnectInternal(RegistrationPhase.OFFLINE, "Disconnected")
        }
    }

    fun sendOptionsPing() {
        val client = transportClient ?: return
        val cfg = currentConfig
        if (!client.isConnected || !cfg.isConfigured) return
        scope.launch {
            sendOptionsPingInternal(client, cfg)
        }
    }

    private suspend fun sendOptionsPingInternal(client: SipTransportClient, cfg: SipAccountConfig) {
        if (!client.isConnected || !cfg.isConfigured) return
        val branch = SipMessage.generateBranch()
        val cseq = cseqGen.incrementAndGet()
        val callId = SipMessage.generateToken(8)
        val fromUri = "sip:${cfg.username.trim()}@${cfg.domain.trim()}"
        val req = SipMessage.formatRequest(
            method = "OPTIONS",
            requestUri = "sip:${cfg.domain.trim()}",
            headers = listOf(
                "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=$branch;rport",
                "Max-Forwards" to "70",
                "From" to "<$fromUri>;tag=${SipMessage.generateToken(5)}",
                "To" to "<sip:${cfg.domain.trim()}>",
                "Call-ID" to "$callId@${client.localIp}",
                "CSeq" to "$cseq OPTIONS",
                "Accept" to "application/sdp",
                "User-Agent" to USER_AGENT
            )
        )
        optionsSentAtMs = System.currentTimeMillis()
        SipLogger.tx("SIP", "OPTIONS sip:${cfg.domain.trim()}")
        client.send(req)
    }

    fun placeCall(destinationInput: String): Result<Unit> {
        val cleaned = normalizeDialTarget(destinationInput)
        if (cleaned.isEmpty()) return Result.failure(IllegalArgumentException("Enter a number or SIP URI"))
        val cfg = currentConfig
        if (!cfg.isConfigured) return Result.failure(IllegalStateException("SIP account is not configured"))
        val client = transportClient
        if (client?.isConnected != true || !_registrationState.value.isOnline) {
            return Result.failure(IllegalStateException("Not registered on ${cfg.domain} — check SIP connection"))
        }
        if (_activeCall.value?.isLive == true) {
            return Result.failure(IllegalStateException("A call is already in progress"))
        }

        val remoteUri = if (cleaned.startsWith("sip:") || cleaned.startsWith("sips:")) {
            cleaned
        } else if (cleaned.contains('@')) {
            "sip:$cleaned"
        } else {
            "sip:$cleaned@${cfg.domain.trim()}"
        }
        val remoteNum = SipMessage.extractUserFromUri(remoteUri)
        val displayName = resolveContactName(remoteNum) ?: remoteNum
        val callId = "${SipMessage.generateToken(10)}@${client.localIp}"
        val localTag = SipMessage.generateToken(6)
        val branch = SipMessage.generateBranch()
        val cseq = cseqGen.incrementAndGet()
        val rtpPort = primaryRtp.prepareLocalSocket()
        val sdp = SdpHelper.buildAudioSdp(
            localIp = client.localIp,
            localRtpPort = rtpPort,
            codecs = activeCodecsForNetwork(cfg),
            hold = false
        )
        val fromUri = "sip:${cfg.username.trim()}@${cfg.domain.trim()}"
        val fromDisp = cfg.displayName.trim().let { if (it.isNotEmpty()) "\"$it\" " else "" }
        val fromHeader = "$fromDisp<$fromUri>;tag=$localTag"
        val toHeader = "<$remoteUri>"

        val session = SipCallSession(
            callId = callId,
            remoteUri = remoteUri,
            remoteNumber = remoteNum,
            remoteDisplayName = displayName,
            direction = SipCallDirection.OUTGOING,
            state = SipCallState.DIALING,
            localTag = localTag,
            inviteBranch = branch,
            inviteCSeq = cseq,
            inviteFromHeader = fromHeader,
            inviteToHeader = toHeader
        )
        inviteAuthAttempted = false
        _activeCall.value = session
        scope.launch {
            _events.emit(CallEvent.CallStateChanged(session))
            val req = SipMessage.formatRequest(
                method = "INVITE",
                requestUri = remoteUri,
                headers = listOf(
                    "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=$branch;rport",
                    "Max-Forwards" to "70",
                    "From" to fromHeader,
                    "To" to toHeader,
                    "Call-ID" to callId,
                    "CSeq" to "$cseq INVITE",
                    "Contact" to "<sip:${cfg.username.trim()}@${client.localIp}:${client.localPort};transport=${activeTransport.sipValue.lowercase()}>",
                    "Supported" to "replaces, timer",
                    "Allow" to ALLOW_HEADER,
                    "User-Agent" to USER_AGENT,
                    "Content-Type" to "application/sdp"
                ),
                body = sdp
            )
            SipLogger.tx("SIP", "INVITE $remoteUri (Call-ID=${callId.take(14)})")
            client.send(req).onFailure { err ->
                finishActiveCall(outcome = "OUTGOING", reason = "Send failed: ${err.message}")
            }
        }
        return Result.success(Unit)
    }

    fun answerIncomingCall() {
        scope.launch {
            callStateMutex.withLock {
                answerIncomingCallLocked()
            }
        }
    }

    private suspend fun answerIncomingCallLocked() {
        val call = _activeCall.value ?: return
        if (call.state != SipCallState.INCOMING_RINGING) return
        val client = transportClient ?: return
        incomingRingTimeoutJob?.cancel()
        incomingRingTimeoutJob = null
        val cfg = currentConfig
        val rtpPort = primaryRtp.prepareLocalSocket()
        val sdp = SdpHelper.buildAudioSdp(
            localIp = client.localIp,
            localRtpPort = rtpPort,
            codecs = activeCodecsForNetwork(cfg),
            hold = false
        )
        val localTag = call.localTag.ifEmpty { SipMessage.generateToken(6) }
        val toWithTag = if (call.inviteToHeader.contains("tag=")) call.inviteToHeader else "${call.inviteToHeader};tag=$localTag"

        val headers = mutableListOf<Pair<String, String>>()
        call.inviteViaHeaders.forEach { headers.add("Via" to it) }
        call.inviteRecordRoute.forEach { headers.add("Record-Route" to it) }
        headers.add("From" to call.inviteFromHeader)
        headers.add("To" to toWithTag)
        headers.add("Call-ID" to call.callId)
        headers.add("CSeq" to "${call.inviteCSeq} INVITE")
        headers.add("Contact" to buildLocalContactUri(client))
        headers.add("Allow" to ALLOW_HEADER)
        headers.add("User-Agent" to USER_AGENT)
        headers.add("Content-Type" to "application/sdp")

        val resp = SipMessage.formatResponse(200, "OK", headers, sdp)
        SipLogger.tx("SIP", "200 OK (Answer Call-ID=${call.callId.take(14)})")
        client.send(resp)

        val updated = call.copy(
            state = SipCallState.CONNECTING,
            localTag = localTag,
            inviteToHeader = toWithTag,
            connectedAtMs = System.currentTimeMillis()
        )
        _activeCall.value = updated
        _events.emit(CallEvent.CallStateChanged(updated))

        if (call.remoteRtpHost.isNotBlank() && call.remoteRtpPort > 0) {
            startRtpForSession(updated)
        }
    }

    fun answerWaitingCallAndHoldCurrent() {
        scope.launch {
            callStateMutex.withLock {
                val waiting = _waitingCall.value ?: return@withLock
                val current = _activeCall.value
                if (current?.isLive == true && !current.isOnHold) {
                    toggleHoldLocked()
                }
                _waitingCall.value = null
                _activeCall.value = waiting
                answerIncomingCallLocked()
            }
        }
    }

    fun declineWaitingCall() {
        scope.launch {
            callStateMutex.withLock {
                val waiting = _waitingCall.value ?: return@withLock
                sendBusyHere(waiting, onAnotherCall = true)
                recentlyCancelledCallIds[waiting.callId.trim().lowercase()] = System.currentTimeMillis() to waiting
                _events.emit(
                    CallEvent.CallEnded(
                        session = waiting.copy(state = SipCallState.ENDED),
                        outcome = "REJECTED",
                        durationSec = 0,
                        reason = "Busy Here — on another call"
                    )
                )
                _waitingCall.value = null
            }
        }
    }

    fun hangupOrReject() {
        scope.launch {
            callStateMutex.withLock {
                val call = _activeCall.value ?: return@withLock
                val client = transportClient
                when {
                    call.direction == SipCallDirection.INCOMING && call.state == SipCallState.INCOMING_RINGING -> {
                        sendBusyHere(call)
                        finishActiveCallLocked(outcome = "REJECTED", reason = "Declined (486 Busy Here)")
                    }
                    call.direction == SipCallDirection.OUTGOING &&
                        (call.state == SipCallState.DIALING || call.state == SipCallState.OUTGOING_RINGING) -> {
                        if (client?.isConnected == true) {
                            val cancelReq = SipMessage.formatRequest(
                                method = "CANCEL",
                                requestUri = call.remoteUri,
                                headers = listOf(
                                    "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${call.inviteBranch};rport",
                                    "Max-Forwards" to "70",
                                    "From" to call.inviteFromHeader,
                                    "To" to call.inviteToHeader.substringBefore(";tag="),
                                    "Call-ID" to call.callId,
                                    "CSeq" to "${call.inviteCSeq} CANCEL",
                                    "User-Agent" to USER_AGENT
                                )
                            )
                            SipLogger.tx("SIP", "CANCEL ${call.remoteUri}")
                            client.send(cancelReq)
                        }
                        finishActiveCallLocked(outcome = "OUTGOING", reason = "Cancelled")
                    }
                    else -> {
                        if (client?.isConnected == true) {
                            sendBye(call, client)
                        }
                        val outcome = if (call.direction == SipCallDirection.INCOMING) "INCOMING" else "OUTGOING"
                        finishActiveCallLocked(outcome = outcome, reason = "Call ended")
                    }
                }
            }
        }
    }

    fun toggleMute() {
        val call = _activeCall.value ?: return
        val next = !call.isMuted
        primaryRtp.setMuted(next)
        _activeCall.value = call.copy(isMuted = next)
    }

    fun setAudioRoute(route: AudioRoute) {
        _activeCall.update { it?.copy(audioRoute = route) }
    }

    fun toggleHold() {
        scope.launch {
            callStateMutex.withLock {
                toggleHoldLocked()
            }
        }
    }

    private suspend fun toggleHoldLocked() {
        val call = _activeCall.value ?: return
        val client = transportClient ?: return
        if (call.state != SipCallState.ACTIVE && call.state != SipCallState.ON_HOLD) return
        val nextHold = !call.isOnHold
        primaryRtp.setOnHold(nextHold)

        val updated = call.copy(
            isOnHold = nextHold,
            state = if (nextHold) SipCallState.ON_HOLD else SipCallState.ACTIVE,
            statusNote = if (nextHold) "Call on hold" else null
        )
        _activeCall.value = updated
        _events.emit(CallEvent.CallStateChanged(updated))
        val sdp = SdpHelper.buildAudioSdp(
            localIp = client.localIp,
            localRtpPort = primaryRtp.localRtpPort.takeIf { it > 0 } ?: primaryRtp.prepareLocalSocket(),
            codecs = activeCodecsForNetwork(currentConfig),
            hold = nextHold
        )
        val cseq = cseqGen.incrementAndGet()
        val reqUri = call.inviteContactUri.ifBlank { call.remoteUri }
        val req = SipMessage.formatRequest(
            method = "INVITE",
            requestUri = reqUri,
            headers = listOf(
                "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${SipMessage.generateBranch()};rport",
                "Max-Forwards" to "70",
                "From" to call.inviteFromHeader,
                "To" to call.inviteToHeader,
                "Call-ID" to call.callId,
                "CSeq" to "$cseq INVITE",
                "Contact" to buildLocalContactUri(client),
                "Content-Type" to "application/sdp",
                "User-Agent" to USER_AGENT
            ),
            body = sdp
        )
        SipLogger.tx("SIP", "re-INVITE (${if (nextHold) "HOLD" else "RESUME"})")
        client.send(req)
    }

    fun sendDtmf(digit: Char) {
        val call = _activeCall.value ?: return
        if (!call.isLive) return
        primaryRtp.sendDtmf(digit)
        val client = transportClient ?: return
        scope.launch {
            val cseq = cseqGen.incrementAndGet()
            val reqUri = call.inviteContactUri.ifBlank { call.remoteUri }
            val body = "Signal=$digit\r\nDuration=160\r\n"
            val req = SipMessage.formatRequest(
                method = "INFO",
                requestUri = reqUri,
                headers = listOf(
                    "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${SipMessage.generateBranch()};rport",
                    "Max-Forwards" to "70",
                    "From" to call.inviteFromHeader,
                    "To" to call.inviteToHeader,
                    "Call-ID" to call.callId,
                    "CSeq" to "$cseq INFO",
                    "Content-Type" to "application/dtmf-relay",
                    "User-Agent" to USER_AGENT
                ),
                body = body
            )
            SipLogger.tx("DTMF", "RTP RFC4733 + SIP INFO '$digit'")
            client.send(req)
        }
    }

    fun transferCall(targetInput: String): Result<Unit> {
        val call = _activeCall.value ?: return Result.failure(IllegalStateException("No active call"))
        val client = transportClient ?: return Result.failure(IllegalStateException("SIP disconnected"))
        val cleaned = normalizeDialTarget(targetInput)
        if (cleaned.isEmpty()) return Result.failure(IllegalArgumentException("Enter a transfer target"))
        val referUri = if (cleaned.startsWith("sip:")) cleaned else "sip:$cleaned@${currentConfig.domain.trim()}"

        _activeCall.value = call.copy(
            state = SipCallState.TRANSFERRING,
            statusNote = "Transferring to $cleaned…"
        )
        scope.launch {
            val cseq = cseqGen.incrementAndGet()
            val req = SipMessage.formatRequest(
                method = "REFER",
                requestUri = call.inviteContactUri.ifBlank { call.remoteUri },
                headers = listOf(
                    "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${SipMessage.generateBranch()};rport",
                    "Max-Forwards" to "70",
                    "From" to call.inviteFromHeader,
                    "To" to call.inviteToHeader,
                    "Call-ID" to call.callId,
                    "CSeq" to "$cseq REFER",
                    "Refer-To" to "<$referUri>",
                    "Referred-By" to "<sip:${currentConfig.username.trim()}@${currentConfig.domain.trim()}>",
                    "User-Agent" to USER_AGENT
                )
            )
            SipLogger.tx("SIP", "REFER -> $referUri")
            client.send(req)
        }
        return Result.success(Unit)
    }

    fun toggleRecording(outputFile: File) {
        val call = _activeCall.value ?: return
        if (!call.isRecording) {
            primaryRtp.startRecording(outputFile).onSuccess { path ->
                _activeCall.value = call.copy(isRecording = true, recordingPath = path)
            }.onFailure { err ->
                scope.launch { _events.emit(CallEvent.ToastMessage("Recording failed: ${err.message}")) }
            }
        } else {
            primaryRtp.stopRecording()
            _activeCall.value = call.copy(isRecording = false)
            scope.launch { _events.emit(CallEvent.ToastMessage("Recording saved in app storage")) }
        }
    }

    private fun connectAndRegister(
        config: SipAccountConfig,
        transportToUse: SipTransport = if (config.transport == SipTransport.AUTO) activeTransport else config.transport
    ) {
        cancelKeepAliveAndRefresh()
        reconnectJob?.cancel()
        reconnectJob = null
        connectJob?.cancel()

        val host = config.effectiveHost
        val port = config.effectivePort ?: return
        val attemptTransport = if (transportToUse == SipTransport.AUTO) SipTransport.UDP else transportToUse
        activeTransport = attemptTransport
        attemptedTransports.add(attemptTransport)
        val attemptId = connectAttemptGen.incrementAndGet()

        val oldClient = transportClient
        transportClient = null
        oldClient?.disconnect()

        _registrationState.value = _registrationState.value.copy(
            phase = RegistrationPhase.CONNECTING,
            statusMessage = "Connecting to $host:$port (${attemptTransport.sipValue})…",
            activeTransport = attemptTransport,
            activeEndpoint = "$host:$port",
            lastError = null
        )

        connectJob = scope.launch {
            var createdClient: SipTransportClient? = null
            val client = SipTransportClient(
                host = host,
                port = port,
                transport = attemptTransport,
                onMessageReceived = { raw ->
                    if (attemptId == connectAttemptGen.get() && createdClient === transportClient) {
                        handleIncomingRaw(raw)
                    }
                },
                onTransportError = { err ->
                    if (manualDisconnect || attemptId != connectAttemptGen.get() || createdClient !== transportClient) {
                        return@SipTransportClient
                    }
                    recordTransportFailure(attemptTransport, err)
                    if (tryAutoFailover(config, attemptTransport, err)) return@SipTransportClient
                    val summary = formatFailureSummary(host, port)
                    setRegistrationOffline(summary)
                    scheduleReconnect(reason = summary)
                }
            )
            createdClient = client
            val result = client.connect(timeoutMs = 5_000)
            if (attemptId != connectAttemptGen.get() || manualDisconnect) {
                client.disconnect()
                return@launch
            }
            if (result.isFailure) {
                val err = result.exceptionOrNull()?.message ?: "Cannot reach $host:$port"
                client.disconnect()
                recordTransportFailure(attemptTransport, err)
                if (tryAutoFailover(config, attemptTransport, err)) return@launch
                val summary = formatFailureSummary(host, port)
                setRegistrationOffline(summary)
                scheduleReconnect(reason = summary)
                return@launch
            }
            transportClient = client
            registerCallId = "${SipMessage.generateToken(10)}@${SipMessage.formatHostForUri(client.localIp)}"
            registerTag = SipMessage.generateToken(6)
            registerAuthAttempted = false
            registerAuthRetryCount = 0
            registerPublicIp = null
            registerPublicPort = null
            sendRegister(client, expires = resolveExpirySec(config), attemptId = attemptId)
        }
    }

    private fun recordTransportFailure(transport: SipTransport, reason: String) {
        val shortReason = when {
            reason.contains("refused", ignoreCase = true) -> "refused"
            reason.contains("timeout", ignoreCase = true) || reason.contains("timed out", ignoreCase = true) -> "no reply"
            reason.contains("unreachable", ignoreCase = true) -> "unreachable"
            reason.contains("Unable to resolve host", ignoreCase = true) || reason.contains("UnknownHost", ignoreCase = true) -> "DNS error"
            reason.contains("closed", ignoreCase = true) -> "closed"
            else -> reason.take(40)
        }
        val entry = "${transport.sipValue}: $shortReason"
        if (transportFailureReasons.none { it.startsWith("${transport.sipValue}:") }) {
            transportFailureReasons.add(entry)
        }
    }

    private fun formatFailureSummary(host: String, port: Int): String {
        val detail = transportFailureReasons.joinToString(", ")
        return if (detail.isNotBlank()) {
            "$host:$port — $detail"
        } else {
            "No reply from $host:$port"
        }
    }

    private fun tryAutoFailover(config: SipAccountConfig, failedTransport: SipTransport, reason: String): Boolean {
        if (config.transport != SipTransport.AUTO || manualDisconnect) return false
        val fallback = when (failedTransport) {
            SipTransport.UDP -> SipTransport.TCP
            SipTransport.TCP -> SipTransport.UDP
            else -> return false
        }
        if (attemptedTransports.contains(fallback)) return false
        SipLogger.info("SIP", "AUTO transport switching ${failedTransport.sipValue} -> ${fallback.sipValue} ($reason)")
        connectAndRegister(config, fallback)
        return true
    }

    private suspend fun sendRegister(
        client: SipTransportClient,
        expires: Int,
        authHeader: Pair<String, String>? = null,
        attemptId: Long = connectAttemptGen.get(),
        isAuthRetry: Boolean = false
    ) {
        if (attemptId != connectAttemptGen.get() || client !== transportClient) return
        val cfg = currentConfig
        val host = cfg.effectiveHost
        val port = cfg.effectivePort ?: 5060
        val txp = activeTransport
        val localHost = SipMessage.formatHostForUri(client.localIp)
        val contactHost = registerPublicIp?.let { SipMessage.formatHostForUri(it) } ?: localHost
        val contactPort = registerPublicPort ?: client.localPort
        val aor = "sip:${cfg.username.trim()}@${cfg.domain.trim()}"
        val regUri = "sip:${cfg.domain.trim()}"
        val cseq = cseqGen.incrementAndGet()
        val branch = SipMessage.generateBranch()
        val headers = mutableListOf(
            "Via" to "SIP/2.0/${txp.sipValue} $localHost:${client.localPort};branch=$branch;rport",
            "Max-Forwards" to "70",
            "From" to "<$aor>;tag=$registerTag",
            "To" to "<$aor>",
            "Call-ID" to registerCallId,
            "CSeq" to "$cseq REGISTER",
            "Contact" to "<sip:${cfg.username.trim()}@$contactHost:$contactPort;transport=${txp.sipValue.lowercase()}>;expires=$expires",
            "Expires" to "$expires",
            "Allow" to ALLOW_HEADER,
            "User-Agent" to USER_AGENT
        )
        if (authHeader != null) headers.add(authHeader)
        val raw = SipMessage.formatRequest("REGISTER", regUri, headers)
        SipLogger.tx(
            "SIP",
            "REGISTER $regUri via ${txp.sipValue} -> $host:$port (Expires=$expires${if (authHeader != null) ", Auth" else ""})"
        )
        client.send(raw).onFailure { err ->
            if (attemptId != connectAttemptGen.get() || client !== transportClient) return
            recordTransportFailure(txp, err.message ?: "send failed")
            if (tryAutoFailover(cfg, txp, err.message ?: "send failed")) return
            val summary = formatFailureSummary(host, port)
            setRegistrationOffline(summary)
            scheduleReconnect(reason = summary)
            return
        }
        if (expires > 0) {
            registerTimeoutJob?.cancel()
            registerTimeoutJob = scope.launch {
                val isUdp = txp == SipTransport.UDP
                if (isUdp && !isAuthRetry) {
                    // RFC 3261 UDP retransmissions (same branch, CSeq, Call-ID) before timing out
                    val retransmitDelays = if (currentNetworkTier == NetworkTier.GEN_2G) {
                        longArrayOf(1_000L, 2_000L, 4_000L, 4_000L)
                    } else {
                        longArrayOf(700L, 1_400L, 2_500L, 2_800L)
                    }
                    for (idx in retransmitDelays.indices) {
                        delay(retransmitDelays[idx])
                        if (manualDisconnect || attemptId != connectAttemptGen.get() || client !== transportClient) return@launch
                        if (_registrationState.value.isOnline || _registrationState.value.phase != RegistrationPhase.CONNECTING) return@launch
                        if (registerAuthAttempted) return@launch
                        if (idx < retransmitDelays.lastIndex) {
                            SipLogger.tx("SIP", "REGISTER retransmit #${idx + 1} via UDP -> $host:$port")
                            client.send(raw)
                        }
                    }
                } else {
                    val timeoutMs = if (currentNetworkTier == NetworkTier.GEN_2G) 12_000L else 7_000L
                    delay(timeoutMs)
                }
                if (manualDisconnect || attemptId != connectAttemptGen.get() || client !== transportClient) return@launch
                if (!_registrationState.value.isOnline && _registrationState.value.phase == RegistrationPhase.CONNECTING) {
                    SipLogger.warn("SIP", "408 Timeout waiting for REGISTER response on ${txp.sipValue}")
                    recordTransportFailure(txp, "no reply")
                    if (!isAuthRetry && tryAutoFailover(cfg, txp, "REGISTER timeout")) return@launch
                    val summary = formatFailureSummary(host, port)
                    setRegistrationOffline(summary)
                    scheduleReconnect(reason = summary)
                }
            }
        }
    }

    private fun handleIncomingRaw(raw: String) {
        val msg = SipMessage.parse(raw) ?: return
        SipLogger.rx("SIP", msg.summary())
        scope.launch {
            callStateMutex.withLock {
                if (msg.isResponse) {
                    handleResponse(msg)
                } else {
                    handleRequest(msg)
                }
            }
        }
    }

    private suspend fun handleResponse(msg: SipMessage) {
        when (msg.cSeqMethod) {
            "REGISTER" -> handleRegisterResponse(msg)
            "INVITE" -> handleInviteResponse(msg)
            "OPTIONS" -> {
                if (optionsSentAtMs > 0L) {
                    val rtt = (System.currentTimeMillis() - optionsSentAtMs).coerceAtLeast(1L)
                    _registrationState.update { it.copy(rttMs = rtt) }
                }
            }
            "REFER" -> {
                if (msg.statusCode in 200..299) {
                    _events.emit(CallEvent.ToastMessage("Transfer accepted by server (${msg.statusCode})"))
                    _activeCall.update { it?.copy(statusNote = "Transfer accepted by server") }
                } else {
                    val desc = SipErrorMapper.describeStatusCode(msg.statusCode, msg.reasonPhrase)
                    _events.emit(CallEvent.ToastMessage("Transfer unavailable: $desc"))
                    _activeCall.update {
                        it?.copy(
                            state = if (it.isOnHold) SipCallState.ON_HOLD else SipCallState.ACTIVE,
                            statusNote = "Transfer unsupported (${msg.statusCode})"
                        )
                    }
                }
            }
        }
    }

    private suspend fun handleRegisterResponse(msg: SipMessage) {
        if (msg.callId.isNotBlank() && msg.callId != registerCallId) return
        val code = msg.statusCode
        if (code in 100..199) return
        registerTimeoutJob?.cancel()

        // Capture NAT-reflected public address/port from top Via header (RFC 3581)
        msg.viaList.firstOrNull()?.let { via ->
            SipMessage.extractViaReceived(via)?.let { registerPublicIp = it }
            SipMessage.extractViaRport(via)?.let { registerPublicPort = it }
        }

        val attemptId = connectAttemptGen.get()
        when {
            code in 200..299 -> {
                reconnectAttempt = 0
                lastSuccessfulTransport = activeTransport
                attemptedTransports.clear()
                transportFailureReasons.clear()
                registerAuthRetryCount = 0
                val grantedExpires = SipMessage.extractContactExpires(msg.contact)
                    ?: msg.expires
                    ?: resolveExpirySec(currentConfig)
                val safeExpires = grantedExpires.coerceAtLeast(30)
                val cfg = currentConfig
                lastRegisteredEndpoint = "${cfg.effectiveHost}:${cfg.effectivePort}/${activeTransport.sipValue}"
                _registrationState.value = SipRegistrationState(
                    phase = RegistrationPhase.REGISTERED,
                    statusMessage = "Online on ${cfg.domain} (${activeTransport.sipValue})",
                    lastResponseCode = code,
                    lastRegisteredAtMs = System.currentTimeMillis(),
                    nextRefreshInSec = safeExpires,
                    reconnectAttempt = 0,
                    activeTransport = activeTransport,
                    activeEndpoint = "${cfg.effectiveHost}:${cfg.effectivePort}",
                    rttMs = _registrationState.value.rttMs,
                    lastError = null
                )
                startKeepAliveAndRefresh(safeExpires)
            }
            code == 401 || code == 407 -> {
                val client = transportClient ?: return
                val challenge = SipDigestAuth.parseChallenge(msg)
                if (challenge == null) {
                    setRegistrationError("Server sent unsupported auth scheme ($code)", code)
                    return
                }
                if (registerAuthAttempted && !(challenge.stale && registerAuthRetryCount < 1)) {
                    _registrationState.value = _registrationState.value.copy(
                        phase = RegistrationPhase.AUTH_FAILED,
                        statusMessage = SipErrorMapper.describeStatusCode(code, msg.reasonPhrase),
                        lastResponseCode = code,
                        lastError = "Invalid SIP username or password"
                    )
                    cancelKeepAliveAndRefresh()
                    return
                }
                if (registerAuthAttempted && challenge.stale) {
                    registerAuthRetryCount++
                }
                registerAuthAttempted = true
                val authHeader = SipDigestAuth.buildAuthorizationHeader(
                    challenge = challenge,
                    username = currentConfig.effectiveAuthUser,
                    password = currentConfig.password,
                    method = "REGISTER",
                    uri = "sip:${currentConfig.domain.trim()}"
                )
                sendRegister(
                    client = client,
                    expires = resolveExpirySec(currentConfig),
                    authHeader = authHeader,
                    attemptId = attemptId,
                    isAuthRetry = true
                )
            }
            code == 403 -> {
                _registrationState.value = _registrationState.value.copy(
                    phase = RegistrationPhase.AUTH_FAILED,
                    statusMessage = SipErrorMapper.describeStatusCode(code, msg.reasonPhrase),
                    lastResponseCode = code,
                    lastError = "403 Forbidden — verify credentials or allowed IP with ${currentConfig.domain}"
                )
                cancelKeepAliveAndRefresh()
            }
            else -> {
                val desc = SipErrorMapper.describeStatusCode(code, msg.reasonPhrase)
                setRegistrationError(desc, code)
                scheduleReconnect(reason = desc)
            }
        }
    }

    private suspend fun handleInviteResponse(msg: SipMessage) {
        val call = _activeCall.value ?: return
        if (call.callId != msg.callId) return
        val client = transportClient ?: return
        val code = msg.statusCode
        val remoteTag = SipMessage.extractTag(msg.to)
        val contactUri = SipMessage.extractUri(msg.contact).ifBlank { call.inviteContactUri }

        when (code) {
            100 -> {
                _activeCall.value = call.copy(statusNote = "Trying…", lastSipCode = 100)
            }
            180, 182, 183 -> {
                val updated = call.copy(
                    state = SipCallState.OUTGOING_RINGING,
                    remoteTag = remoteTag.ifBlank { call.remoteTag },
                    inviteToHeader = msg.to.ifBlank { call.inviteToHeader },
                    inviteContactUri = contactUri,
                    lastSipCode = code,
                    statusNote = when (code) {
                        180 -> "Ringing…"
                        182 -> "On another call (Waiting)…"
                        else -> "Session progress…"
                    }
                )
                _activeCall.value = updated
                _events.emit(CallEvent.CallStateChanged(updated))
                if (code == 182 && call.lastSipCode != 182) {
                    _events.emit(CallEvent.CarrierNotice(CarrierAnnouncement.ON_ANOTHER_CALL))
                }
            }
            in 200..299 -> {
                sendAck(call, msg, client)
                val remoteMedia = SdpHelper.parseRemoteMedia(msg.body)
                val codec = if (remoteMedia != null) {
                    SdpHelper.chooseNegotiatedCodec(remoteMedia, activeCodecsForNetwork(currentConfig))
                } else SipCodec.PCMU

                val updated = call.copy(
                    state = if (call.isOnHold) SipCallState.ON_HOLD else SipCallState.ACTIVE,
                    connectedAtMs = call.connectedAtMs ?: System.currentTimeMillis(),
                    remoteTag = remoteTag.ifBlank { call.remoteTag },
                    inviteToHeader = msg.to.ifBlank { call.inviteToHeader },
                    inviteContactUri = contactUri,
                    remoteRtpHost = remoteMedia?.host ?: call.remoteRtpHost,
                    remoteRtpPort = remoteMedia?.port ?: call.remoteRtpPort,
                    negotiatedPt = codec.payloadType,
                    activeCodec = codec.sdpName,
                    dtmfPt = remoteMedia?.dtmfPt ?: call.dtmfPt,
                    lastSipCode = code,
                    statusNote = if (call.isOnHold) "Call on hold" else null
                )
                _activeCall.value = updated
                _events.emit(CallEvent.CallStateChanged(updated))
                if (!updated.isOnHold && updated.remoteRtpHost.isNotBlank() && updated.remoteRtpPort > 0) {
                    startRtpForSession(updated)
                }
            }
            401, 407 -> {
                sendAck(call, msg, client)
                if (inviteAuthAttempted) {
                    finishActiveCall("OUTGOING", SipErrorMapper.describeStatusCode(code, msg.reasonPhrase))
                    return
                }
                val challenge = SipDigestAuth.parseChallenge(msg) ?: run {
                    finishActiveCall("OUTGOING", "Authentication challenge unsupported")
                    return
                }
                inviteAuthAttempted = true
                val authHeader = SipDigestAuth.buildAuthorizationHeader(
                    challenge = challenge,
                    username = currentConfig.effectiveAuthUser,
                    password = currentConfig.password,
                    method = "INVITE",
                    uri = call.remoteUri
                )
                val branch = SipMessage.generateBranch()
                val cseq = cseqGen.incrementAndGet()
                val rtpPort = primaryRtp.localRtpPort.takeIf { it > 0 } ?: primaryRtp.prepareLocalSocket()
                val sdp = SdpHelper.buildAudioSdp(client.localIp, rtpPort, activeCodecsForNetwork(currentConfig))
                val updatedCall = call.copy(inviteBranch = branch, inviteCSeq = cseq)
                _activeCall.value = updatedCall
                val retryReq = SipMessage.formatRequest(
                    method = "INVITE",
                    requestUri = call.remoteUri,
                    headers = listOf(
                        "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=$branch;rport",
                        "Max-Forwards" to "70",
                        "From" to call.inviteFromHeader,
                        "To" to call.inviteToHeader,
                        "Call-ID" to call.callId,
                        "CSeq" to "$cseq INVITE",
                        "Contact" to "<sip:${currentConfig.username.trim()}@${client.localIp}:${client.localPort};transport=${activeTransport.sipValue.lowercase()}>",
                        "Allow" to ALLOW_HEADER,
                        "User-Agent" to USER_AGENT,
                        authHeader,
                        "Content-Type" to "application/sdp"
                    ),
                    body = sdp
                )
                SipLogger.tx("SIP", "INVITE (authenticated retry)")
                client.send(retryReq)
            }
            else -> {
                sendAck(call, msg, client)
                val reasonHeaders = (msg.headerValues("reason") + msg.headerValues("x-call-status")).joinToString(" | ")
                val desc = SipErrorMapper.describeStatusCode(code, msg.reasonPhrase)
                val announcement = SipErrorMapper.resolveCarrierAnnouncement(code, msg.reasonPhrase, reasonHeaders)
                finishActiveCall("OUTGOING", desc, announcement)
            }
        }
    }

    private suspend fun handleRequest(msg: SipMessage) {
        when (msg.method) {
            "INVITE" -> handleIncomingInvite(msg)
            "ACK" -> {
                val call = _activeCall.value ?: return
                if (call.callId == msg.callId && call.state == SipCallState.CONNECTING) {
                    val active = call.copy(
                        state = SipCallState.ACTIVE,
                        connectedAtMs = call.connectedAtMs ?: System.currentTimeMillis(),
                        statusNote = null
                    )
                    _activeCall.value = active
                    _events.emit(CallEvent.CallStateChanged(active))
                }
            }
            "CANCEL" -> handleIncomingCancel(msg)
            "BYE" -> handleIncomingBye(msg)
            "OPTIONS" -> sendOptionsOk(msg)
            "NOTIFY" -> sendGenericOk(msg)
            else -> {
                SipLogger.warn("SIP", "Unhandled method ${msg.method} -> replying 405")
                sendResponseForRequest(msg, 405, "Method Not Allowed")
            }
        }
    }

    private suspend fun handleIncomingInvite(msg: SipMessage) {
        val callId = msg.callId.trim()
        val callIdKey = callId.lowercase()
        val now = System.currentTimeMillis()
        recentlyRejectedCallResponses.entries.removeIf { now - it.value.first > 45_000L }
        recentlyCancelledCallIds.entries.removeIf { now - it.value.first > 45_000L }

        // If account is switched off / manually disconnected, immediately reply 480 Temporarily Unavailable
        if (manualDisconnect || !currentConfig.isConfigured) {
            sendResponseForRequest(msg, 480, "Temporarily Unavailable", SWITCHED_OFF_REASON_HEADERS)
            return
        }

        // If we already received CANCEL or finished this Call-ID, immediately reply 487 and never re-ring on UDP retransmits
        if (recentlyCancelledCallIds.containsKey(callIdKey)) {
            val prevSession = recentlyCancelledCallIds[callIdKey]?.second
            if (prevSession != null) {
                sendSimpleResponse(prevSession, 487, "Request Terminated")
            } else {
                sendResponseForRequest(msg, 487, "Request Terminated")
            }
            return
        }

        // If we just rejected this Call-ID, immediately reply 486 Busy Here to UDP INVITE retransmits
        recentlyRejectedCallResponses[callIdKey]?.let { (_, rejectedSession) ->
            sendBusyHere(rejectedSession)
            return
        }

        // Prevent duplicate notifications from SIP UDP INVITE retransmissions
        if (seenIncomingCallIds.contains(callIdKey)) {
            val active = _activeCall.value
            if (active != null && active.callId.trim().equals(callId, ignoreCase = true) && active.state == SipCallState.INCOMING_RINGING) {
                sendSimpleResponse(active, 180, "Ringing")
            }
            return
        }
        val active = _activeCall.value
        // Handle re-INVITE for hold/resume inside active dialog
        if (active != null && active.callId.trim().equals(callId, ignoreCase = true) && active.isLive) {
            val media = SdpHelper.parseRemoteMedia(msg.body)
            val remoteHeld = media?.direction == "sendonly" || media?.direction == "inactive"
            val updated = active.copy(
                isOnHold = remoteHeld,
                state = if (remoteHeld) SipCallState.ON_HOLD else SipCallState.ACTIVE,
                statusNote = if (remoteHeld) "Remote party placed call on hold" else null
            )
            _activeCall.value = updated
            val client = transportClient ?: return
            val sdp = SdpHelper.buildAudioSdp(
                client.localIp,
                primaryRtp.localRtpPort.takeIf { it > 0 } ?: primaryRtp.prepareLocalSocket(),
                activeCodecsForNetwork(currentConfig),
                hold = remoteHeld
            )
            val headers = msg.viaList.map { "Via" to it } + listOf(
                "From" to msg.from,
                "To" to active.inviteToHeader.ifBlank { msg.to },
                "Call-ID" to callId,
                "CSeq" to msg.cSeqRaw,
                "Content-Type" to "application/sdp"
            )
            client.send(SipMessage.formatResponse(200, "OK", headers, sdp))
            _events.emit(CallEvent.CallStateChanged(updated))
            return
        }

        val remoteUri = SipMessage.extractUri(msg.from)
        val remoteNum = SipMessage.extractUserFromUri(remoteUri).ifBlank { "Unknown" }
        val remoteHeaderName = SipMessage.extractDisplayName(msg.from)
        val resolvedName = resolveContactName(remoteNum) ?: remoteHeaderName.ifBlank { remoteNum }

        val blocked = isBlockedCheck(remoteNum)
        val spamFlagged = isSpamCheck(remoteNum)
        val spamFiltered = spamFlagged && isSpamFilterCheck(remoteNum)

        // Automatically reject blocked or filtered-spam numbers immediately with carrier busy signal
        if (blocked || spamFiltered) {
            val reasonLabel = if (blocked) "Blocked number" else "Spam call filtered"
            SipLogger.warn("SIP", "Auto-rejecting ($reasonLabel) $remoteNum with 486 Busy Here")
            val localTag = SipMessage.generateToken(6)
            val rejectedSession = SipCallSession(
                callId = callId,
                remoteUri = remoteUri,
                remoteNumber = remoteNum,
                remoteDisplayName = resolvedName,
                direction = SipCallDirection.INCOMING,
                state = SipCallState.ENDED,
                localTag = localTag,
                isSpamFlagged = spamFlagged,
                inviteCSeq = msg.cSeqNumber,
                inviteFromHeader = msg.from,
                inviteToHeader = msg.to,
                inviteViaHeaders = msg.viaList
            )
            sendBusyHere(rejectedSession)
            _events.emit(
                CallEvent.CallEnded(
                    session = rejectedSession,
                    outcome = "REJECTED",
                    durationSec = 0,
                    reason = reasonLabel
                )
            )
            return
        }

        seenIncomingCallIds.add(callIdKey)
        val remoteMedia = SdpHelper.parseRemoteMedia(msg.body)
        val codec = if (remoteMedia != null) {
            SdpHelper.chooseNegotiatedCodec(remoteMedia, activeCodecsForNetwork(currentConfig))
        } else SipCodec.PCMU

        val localTag = SipMessage.generateToken(6)
        val session = SipCallSession(
            callId = callId,
            remoteUri = remoteUri,
            remoteNumber = remoteNum,
            remoteDisplayName = resolvedName,
            direction = SipCallDirection.INCOMING,
            state = SipCallState.INCOMING_RINGING,
            localTag = localTag,
            remoteTag = SipMessage.extractTag(msg.from),
            isSpamFlagged = isSpamCheck(remoteNum),
            remoteRtpHost = remoteMedia?.host.orEmpty(),
            remoteRtpPort = remoteMedia?.port ?: 0,
            negotiatedPt = codec.payloadType,
            activeCodec = codec.sdpName,
            dtmfPt = remoteMedia?.dtmfPt ?: 101,
            inviteCSeq = msg.cSeqNumber,
            inviteFromHeader = msg.from,
            inviteToHeader = msg.to,
            inviteViaHeaders = msg.viaList,
            inviteRecordRoute = msg.recordRouteList,
            inviteContactUri = SipMessage.extractUri(msg.contact)
        )

        if (active?.isLive == true) {
            if (_waitingCall.value == null) {
                // Signal 182 Queued (Call Waiting / On another call) so caller & server know subscriber is in a call
                sendSimpleResponse(
                    call = session,
                    code = 182,
                    reason = "Queued",
                    extraHeaders = ON_ANOTHER_CALL_REASON_HEADERS + listOf(
                        "Alert-Info" to "<urn:alert:service:call-waiting>"
                    )
                )
                _waitingCall.value = session
                _events.emit(CallEvent.CallWaiting(session))
            } else {
                sendBusyHere(session, onAnotherCall = true)
            }
        } else {
            // Reply 180 Ringing immediately with Contact header so proxies route CANCEL reliably
            sendSimpleResponse(session, 180, "Ringing")
            _activeCall.value = session
            startIncomingRingTimeoutWatchdog(callIdKey)
            _events.emit(CallEvent.IncomingCall(session))
        }
    }

    private fun startIncomingRingTimeoutWatchdog(callIdKey: String) {
        incomingRingTimeoutJob?.cancel()
        incomingRingTimeoutJob = scope.launch {
            delay(60_000L)
            callStateMutex.withLock {
                val active = _activeCall.value
                if (active != null &&
                    active.callId.trim().equals(callIdKey, ignoreCase = true) &&
                    active.state == SipCallState.INCOMING_RINGING
                ) {
                    SipLogger.warn("CALL", "Incoming call ring timeout (Call-ID=${active.callId.take(14)})")
                    sendSimpleResponse(active, 408, "Request Timeout")
                    finishActiveCallLocked(outcome = "MISSED", reason = "Ring timeout")
                }
            }
        }
    }

    private suspend fun handleIncomingCancel(msg: SipMessage) {
        // Immediately acknowledge CANCEL and send 487 to stop any ghost ringing!
        val cancelCallId = msg.callId.trim()
        val callIdKey = cancelCallId.lowercase()
        sendResponseForRequest(msg, 200, "OK")
        val call = _activeCall.value
        val waiting = _waitingCall.value
        when {
            call != null && call.callId.trim().equals(cancelCallId, ignoreCase = true) -> {
                recentlyCancelledCallIds[callIdKey] = System.currentTimeMillis() to call
                sendSimpleResponse(call, 487, "Request Terminated")
                finishActiveCallLocked(outcome = "MISSED", reason = "Caller cancelled")
            }
            waiting != null && waiting.callId.trim().equals(cancelCallId, ignoreCase = true) -> {
                recentlyCancelledCallIds[callIdKey] = System.currentTimeMillis() to waiting
                sendSimpleResponse(waiting, 487, "Request Terminated")
                _events.emit(
                    CallEvent.CallEnded(
                        session = waiting.copy(state = SipCallState.ENDED),
                        outcome = "MISSED",
                        durationSec = 0,
                        reason = "Caller cancelled"
                    )
                )
                _waitingCall.value = null
            }
            else -> {
                // Record early/out-of-order CANCEL so subsequent INVITE retransmission immediately replies 487 without ringing
                if (callIdKey.isNotEmpty()) {
                    recentlyCancelledCallIds.putIfAbsent(callIdKey, System.currentTimeMillis() to null)
                }
            }
        }
    }

    private suspend fun handleIncomingBye(msg: SipMessage) {
        sendResponseForRequest(msg, 200, "OK")
        val byeCallId = msg.callId.trim()
        val callIdKey = byeCallId.lowercase()
        val call = _activeCall.value
        val waiting = _waitingCall.value
        when {
            call != null && call.callId.trim().equals(byeCallId, ignoreCase = true) -> {
                recentlyCancelledCallIds[callIdKey] = System.currentTimeMillis() to call
                val outcome = if (call.connectedAtMs != null) {
                    if (call.direction == SipCallDirection.INCOMING) "INCOMING" else "OUTGOING"
                } else {
                    if (call.direction == SipCallDirection.INCOMING) "MISSED" else "OUTGOING"
                }
                finishActiveCallLocked(outcome = outcome, reason = "Remote party hung up")
            }
            waiting != null && waiting.callId.trim().equals(byeCallId, ignoreCase = true) -> {
                recentlyCancelledCallIds[callIdKey] = System.currentTimeMillis() to waiting
                _events.emit(
                    CallEvent.CallEnded(
                        session = waiting.copy(state = SipCallState.ENDED),
                        outcome = "MISSED",
                        durationSec = 0,
                        reason = "Caller cancelled"
                    )
                )
                _waitingCall.value = null
            }
        }
    }

    private fun startRtpForSession(session: SipCallSession) {
        primaryRtp.start(
            host = session.remoteRtpHost,
            port = session.remoteRtpPort,
            negotiatedPt = session.negotiatedPt,
            telephoneEventPt = session.dtmfPt,
            noiseReductionEnabled = noiseReductionProvider()
        ).onFailure { err ->
            SipLogger.error("RTP", "Failed to start RTP: ${err.message}")
        }
    }

    private suspend fun finishActiveCall(
        outcome: String,
        reason: String,
        carrierAnnouncement: CarrierAnnouncement? = null
    ) {
        finishActiveCallLocked(outcome, reason, carrierAnnouncement)
    }

    private suspend fun finishActiveCallLocked(
        outcome: String,
        reason: String,
        carrierAnnouncement: CarrierAnnouncement? = null
    ) {
        incomingRingTimeoutJob?.cancel()
        incomingRingTimeoutJob = null
        primaryRtp.stop()
        val call = _activeCall.value ?: return
        val durationSec = call.connectedAtMs?.let {
            ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(0)
        } ?: 0
        val ended = call.copy(state = SipCallState.ENDED, isRecording = false, statusNote = reason)
        _activeCall.value = null
        val key = call.callId.trim().lowercase()
        recentlyCancelledCallIds[key] = System.currentTimeMillis() to ended
        seenIncomingCallIds.remove(key)
        SipLogger.info("CALL", "Call ended: $outcome (${durationSec}s) — $reason")
        _events.emit(CallEvent.CallEnded(ended, outcome, durationSec, reason, carrierAnnouncement))
    }

    private fun buildLocalContactUri(client: SipTransportClient): String {
        val contactHost = registerPublicIp?.let { SipMessage.formatHostForUri(it) }
            ?: SipMessage.formatHostForUri(client.localIp)
        val contactPort = registerPublicPort ?: client.localPort
        return "<sip:${currentConfig.username.trim()}@$contactHost:$contactPort;transport=${activeTransport.sipValue.lowercase()}>"
    }

    private suspend fun sendBye(call: SipCallSession, client: SipTransportClient) {
        val cseq = cseqGen.incrementAndGet()
        val reqUri = call.inviteContactUri.ifBlank { call.remoteUri }
        val req = SipMessage.formatRequest(
            method = "BYE",
            requestUri = reqUri,
            headers = listOf(
                "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${SipMessage.generateBranch()};rport",
                "Max-Forwards" to "70",
                "From" to call.inviteFromHeader,
                "To" to call.inviteToHeader,
                "Call-ID" to call.callId,
                "CSeq" to "$cseq BYE",
                "User-Agent" to USER_AGENT
            )
        )
        SipLogger.tx("SIP", "BYE $reqUri")
        client.send(req)
    }

    private suspend fun sendAck(call: SipCallSession, response: SipMessage, client: SipTransportClient) {
        val ackUri = SipMessage.extractUri(response.contact).ifBlank { call.remoteUri }
        val req = SipMessage.formatRequest(
            method = "ACK",
            requestUri = ackUri,
            headers = listOf(
                "Via" to "SIP/2.0/${activeTransport.sipValue} ${client.localIp}:${client.localPort};branch=${SipMessage.generateBranch()};rport",
                "Max-Forwards" to "70",
                "From" to call.inviteFromHeader,
                "To" to response.to.ifBlank { call.inviteToHeader },
                "Call-ID" to call.callId,
                "CSeq" to "${response.cSeqNumber} ACK",
                "User-Agent" to USER_AGENT
            )
        )
        SipLogger.tx("SIP", "ACK $ackUri")
        client.send(req)
    }

    private suspend fun sendBusyHere(call: SipCallSession, onAnotherCall: Boolean = false) {
        recentlyRejectedCallResponses[call.callId.trim().lowercase()] = System.currentTimeMillis() to call
        sendSimpleResponse(
            call = call,
            code = 486,
            reason = "Busy Here",
            extraHeaders = if (onAnotherCall) ON_ANOTHER_CALL_REASON_HEADERS else BUSY_REASON_HEADERS
        )
    }

    private suspend fun sendSimpleResponse(
        call: SipCallSession,
        code: Int,
        reason: String,
        extraHeaders: List<Pair<String, String>> = emptyList()
    ) {
        val client = transportClient ?: return
        val raw = buildSessionResponse(call, code, reason, extraHeaders, buildLocalContactUri(client))
        SipLogger.tx("SIP", "$code $reason (Call-ID=${call.callId.take(14)})")
        client.send(raw)
    }

    private suspend fun sendResponseForRequest(
        msg: SipMessage,
        code: Int,
        reason: String,
        extraHeaders: List<Pair<String, String>> = emptyList()
    ) {
        val client = transportClient ?: return
        val headers = msg.viaList.map { "Via" to it } + listOf(
            "From" to msg.from,
            "To" to msg.to,
            "Call-ID" to msg.callId,
            "CSeq" to msg.cSeqRaw,
            "User-Agent" to USER_AGENT
        ) + extraHeaders
        client.send(SipMessage.formatResponse(code, reason, headers))
    }

    private suspend fun sendOptionsOk(msg: SipMessage) {
        val client = transportClient ?: return
        val headers = msg.viaList.map { "Via" to it } + listOf(
            "From" to msg.from,
            "To" to msg.to,
            "Call-ID" to msg.callId,
            "CSeq" to msg.cSeqRaw,
            "Allow" to ALLOW_HEADER,
            "Accept" to "application/sdp",
            "User-Agent" to USER_AGENT
        )
        client.send(SipMessage.formatResponse(200, "OK", headers))
    }

    private suspend fun sendGenericOk(msg: SipMessage) = sendResponseForRequest(msg, 200, "OK")

    private fun startKeepAliveAndRefresh(expiresSec: Int) {
        cancelKeepAliveAndRefresh()
        val keepAliveSec = currentConfig.keepAliveIntervalSec.coerceIn(10, 60).let {
            if (currentNetworkTier == NetworkTier.GEN_2G) minOf(it, 20) else it
        }
        keepAliveJob = scope.launch {
            // Immediate silent OPTIONS ping so RTT stays fresh automatically without user popups
            delay(250L)
            transportClient?.takeIf { it.isConnected }?.let { client ->
                sendOptionsPingInternal(client, currentConfig)
            }
            while (!manualDisconnect && _registrationState.value.isOnline) {
                delay(keepAliveSec * 1000L)
                val client = transportClient ?: break
                if (client.isConnected) {
                    client.sendKeepAlive()
                    sendOptionsPingInternal(client, currentConfig)
                }
            }
        }
        val refreshDelaySec = ((expiresSec * 0.78).toInt()).coerceAtLeast(25)
        refreshJob = scope.launch {
            var remaining = refreshDelaySec
            while (remaining > 0 && !manualDisconnect && _registrationState.value.isOnline) {
                _registrationState.update { it.copy(nextRefreshInSec = remaining) }
                delay(1000L)
                remaining--
            }
            val client = transportClient
            if (!manualDisconnect && client?.isConnected == true) {
                registerAuthAttempted = false
                sendRegister(client, expires = resolveExpirySec(currentConfig))
            }
        }
    }

    private fun scheduleReconnect(delayMs: Long? = null, reason: String) {
        if (manualDisconnect || !currentConfig.isConfigured || currentNetworkTier == NetworkTier.NONE) return
        if (_registrationState.value.phase == RegistrationPhase.AUTH_FAILED) return
        reconnectJob?.cancel()
        val backoff = delayMs ?: when (reconnectAttempt) {
            0 -> 4_000L
            1 -> 8_000L
            2 -> 15_000L
            3 -> 30_000L
            else -> 45_000L
        }
        reconnectAttempt++
        SipLogger.warn("SIP", "Reconnecting in ${backoff / 1000}s (attempt #$reconnectAttempt): $reason")
        _registrationState.update { it.copy(reconnectAttempt = reconnectAttempt) }
        reconnectJob = scope.launch {
            delay(backoff)
            if (!manualDisconnect && currentNetworkTier != NetworkTier.NONE &&
                _registrationState.value.phase != RegistrationPhase.AUTH_FAILED
            ) {
                attemptedTransports.clear()
                transportFailureReasons.clear()
                val nextTransport = if (currentConfig.transport == SipTransport.AUTO) {
                    lastSuccessfulTransport ?: SipTransport.UDP
                } else {
                    currentConfig.transport
                }
                connectAndRegister(currentConfig, nextTransport)
            }
        }
    }

    private fun setRegistrationOffline(message: String) {
        _registrationState.update {
            it.copy(
                phase = RegistrationPhase.OFFLINE,
                statusMessage = message,
                nextRefreshInSec = null,
                lastError = message
            )
        }
    }

    private fun setRegistrationError(message: String, code: Int? = null) {
        _registrationState.update {
            it.copy(
                phase = RegistrationPhase.ERROR,
                statusMessage = message,
                lastResponseCode = code,
                nextRefreshInSec = null,
                lastError = message
            )
        }
    }

    private fun disconnectInternal(phase: RegistrationPhase, message: String) {
        connectAttemptGen.incrementAndGet()
        connectJob?.cancel()
        connectJob = null
        cancelKeepAliveAndRefresh()
        reconnectJob?.cancel()
        reconnectJob = null
        primaryRtp.stop()
        val oldClient = transportClient
        transportClient = null
        oldClient?.disconnect()
        lastRegisteredEndpoint = ""
        attemptedTransports.clear()
        transportFailureReasons.clear()
        _registrationState.value = SipRegistrationState(phase = phase, statusMessage = message)
    }

    private fun cancelKeepAliveAndRefresh() {
        keepAliveJob?.cancel()
        refreshJob?.cancel()
        registerTimeoutJob?.cancel()
        keepAliveJob = null
        refreshJob = null
        registerTimeoutJob = null
    }

    private fun resolveExpirySec(cfg: SipAccountConfig): Int {
        return if (cfg.lowBandwidthMode || currentNetworkTier == NetworkTier.GEN_2G) {
            maxOf(cfg.registrationExpirySec, 180)
        } else {
            cfg.registrationExpirySec.coerceIn(60, 3600)
        }
    }

    private fun activeCodecsForNetwork(cfg: SipAccountConfig): List<SipCodec> {
        val chosen = cfg.enabledCodecs.filter { it.nativelySupported }
        if (chosen.isNotEmpty()) return chosen
        return listOf(SipCodec.PCMU, SipCodec.PCMA)
    }

    companion object {
        private const val USER_AGENT = "DialSip-Android/1.0"
        private const val ALLOW_HEADER = "INVITE, ACK, CANCEL, BYE, OPTIONS, INFO, REFER, NOTIFY"
        val BUSY_REASON_HEADERS: List<Pair<String, String>> = listOf(
            "Reason" to "Q.850;cause=17;text=\"User busy\"",
            "Reason" to "SIP;cause=486;text=\"Busy Here\"",
            "X-Call-Status" to "busy-now",
            "X-Asterisk-HangupCauseCode" to "17"
        )
        val ON_ANOTHER_CALL_REASON_HEADERS: List<Pair<String, String>> = listOf(
            "Reason" to "Q.850;cause=17;text=\"User busy\"",
            "Reason" to "SIP;cause=182;text=\"Currently on another call\"",
            "X-Call-Status" to "on-another-call",
            "X-Asterisk-HangupCauseCode" to "17"
        )
        val SWITCHED_OFF_REASON_HEADERS: List<Pair<String, String>> = listOf(
            "Reason" to "Q.850;cause=20;text=\"Subscriber absent\"",
            "Reason" to "SIP;cause=480;text=\"Temporarily Unavailable\"",
            "X-Call-Status" to "switched-off",
            "X-Asterisk-HangupCauseCode" to "20"
        )

        fun buildSessionResponse(
            call: SipCallSession,
            code: Int,
            reason: String,
            extraHeaders: List<Pair<String, String>> = emptyList(),
            contactUri: String? = null
        ): String {
            val headers = mutableListOf<Pair<String, String>>()
            call.inviteViaHeaders.forEach { headers.add("Via" to it) }
            headers.add("From" to call.inviteFromHeader)
            headers.add(
                "To" to if (call.inviteToHeader.contains("tag=")) call.inviteToHeader
                else "${call.inviteToHeader};tag=${call.localTag}"
            )
            headers.add("Call-ID" to call.callId)
            headers.add("CSeq" to "${call.inviteCSeq} INVITE")
            if (!contactUri.isNullOrBlank()) {
                headers.add("Contact" to contactUri)
            }
            headers.add("Allow" to ALLOW_HEADER)
            headers.add("User-Agent" to USER_AGENT)
            headers.addAll(extraHeaders)
            return SipMessage.formatResponse(code, reason, headers)
        }

        fun normalizeDialTarget(input: String): String {
            return input.trim().replace(" ", "").replace("-", "").replace("(", "").replace(")", "")
        }
    }
}
