package com.chune.app.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.chune.app.model.AudioInputOption
import com.chune.app.model.AudioRouteState
import com.chune.app.model.MicProfileType
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StudioInterruptionEvent {
    BECOMING_NOISY,
    FOCUS_LOST_TRANSIENT,
    FOCUS_LOST_PERMANENT,
    FOCUS_GAINED
}

/**
 * AudioRoutingMonitor
 * Dynamically monitors connected microphones (Built-in Phone Mic, USB Audio Interfaces,
 * USB Microphones, Wired Headsets), monitoring outputs (Wired Headphones, USB-C DACs,
 * Bluetooth Headphones, Speaker), `ACTION_AUDIO_BECOMING_NOISY` rapid headphone unplugs,
 * and Android `AudioFocusRequest` phone-call / alarm interruptions.
 */
class AudioRoutingMonitor(private val appContext: Context) {

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var userPreferredInputDeviceId: Int? = null
    private var noisyReceiverRegistered = false

    private val _routeState = MutableStateFlow(AudioRouteState())
    val routeState: StateFlow<AudioRouteState> = _routeState.asStateFlow()

    private val _interruptionEvents = MutableSharedFlow<StudioInterruptionEvent>(extraBufferCapacity = 8)
    val interruptionEvents: SharedFlow<StudioInterruptionEvent> = _interruptionEvents.asSharedFlow()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                _interruptionEvents.tryEmit(StudioInterruptionEvent.FOCUS_LOST_TRANSIENT)
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                _interruptionEvents.tryEmit(StudioInterruptionEvent.FOCUS_LOST_PERMANENT)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                _interruptionEvents.tryEmit(StudioInterruptionEvent.FOCUS_GAINED)
            }
        }
    }

    private val audioFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setAcceptsDelayedFocusGain(true)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
        .build()

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                _interruptionEvents.tryEmit(StudioInterruptionEvent.BECOMING_NOISY)
                refreshDevices()
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun start() {
        refreshDevices()
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        if (!noisyReceiverRegistered) {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(becomingNoisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(becomingNoisyReceiver, filter)
            }
            noisyReceiverRegistered = true
        }
    }

    fun requestStudioAudioFocus(): Boolean {
        val res = audioManager.requestAudioFocus(audioFocusRequest)
        return res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
            res == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
    }

    fun abandonStudioAudioFocus() {
        runCatching { audioManager.abandonAudioFocusRequest(audioFocusRequest) }
    }

    fun stop() {
        abandonStudioAudioFocus()
        if (noisyReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        runCatching {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        }
    }

    fun selectInputDevice(deviceId: Int?) {
        userPreferredInputDeviceId = deviceId
        refreshDevices()
    }

    fun refreshDevices() {
        val rawInputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val rawOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val supportsUnprocessed = audioManager
            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            ?.equals("true", ignoreCase = true) == true

        // Build clean list of usable microphone inputs (excluding telephony/submix/Bluetooth call SCO)
        val inputOptions = mutableListOf<AudioInputOption>()
        var primaryBottomBuiltinMic: AudioDeviceInfo? = null
        var fallbackBuiltinMic: AudioDeviceInfo? = null

        for (dev in rawInputs) {
            if (!dev.isSource) continue
            when (dev.type) {
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY -> {
                    val productName = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB Microphone"
                    inputOptions.add(
                        AudioInputOption(
                            deviceId = dev.id,
                            displayName = "USB: $productName",
                            profile = MicProfileType.EXTERNAL_USB_MIC,
                            isUsb = true
                        )
                    )
                }

                AudioDeviceInfo.TYPE_WIRED_HEADSET -> {
                    inputOptions.add(
                        AudioInputOption(
                            deviceId = dev.id,
                            displayName = "Wired Headset Mic",
                            profile = MicProfileType.WIRED_HEADSET_MIC,
                            isUsb = false
                        )
                    )
                }

                AudioDeviceInfo.TYPE_BUILTIN_MIC -> {
                    val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) dev.address else ""
                    if (addr.contains("bottom", ignoreCase = true) && primaryBottomBuiltinMic == null) {
                        primaryBottomBuiltinMic = dev
                    } else if (fallbackBuiltinMic == null) {
                        fallbackBuiltinMic = dev
                    }
                }
            }
        }

        val chosenBuiltin = primaryBottomBuiltinMic ?: fallbackBuiltinMic
        if (chosenBuiltin != null) {
            inputOptions.add(
                AudioInputOption(
                    deviceId = chosenBuiltin.id,
                    displayName = "Phone Microphone (Universal Adapted)",
                    profile = MicProfileType.BUILTIN_PHONE_MIC,
                    isUsb = false
                )
            )
        }

        // Priority order when automatic:
        //  1. User-selected mic (if still connected)
        //  2. Connected External USB Microphone / Audio Interface
        //  3. Wired Headset Mic
        //  4. Built-in Phone Microphone (Universal Adapted)
        val activeInput = inputOptions.firstOrNull { it.deviceId == userPreferredInputDeviceId }
            ?: inputOptions.firstOrNull { it.isUsb }
            ?: inputOptions.firstOrNull { it.profile == MicProfileType.WIRED_HEADSET_MIC }
            ?: inputOptions.firstOrNull()
            ?: AudioInputOption(0, "Phone Microphone", MicProfileType.BUILTIN_PHONE_MIC, false)

        // Inspect outputs for isolated headphone monitoring
        var headphoneOutput: AudioDeviceInfo? = null
        var bluetoothOutput: AudioDeviceInfo? = null
        var speakerOutput: AudioDeviceInfo? = null

        for (outDev in rawOutputs) {
            if (!outDev.isSink) continue
            when (outDev.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_ACCESSORY,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_LINE_DIGITAL -> {
                    if (headphoneOutput == null) headphoneOutput = outDev
                }

                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST -> {
                    if (bluetoothOutput == null) bluetoothOutput = outDev
                }

                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                    if (speakerOutput == null) speakerOutput = outDev
                }
            }
        }

        val chosenOut = headphoneOutput ?: bluetoothOutput ?: speakerOutput
        val hasHeadphones = (headphoneOutput != null) || (bluetoothOutput != null)
        val isBt = (headphoneOutput == null) && (bluetoothOutput != null)

        val outName = when {
            headphoneOutput != null -> {
                when (headphoneOutput.type) {
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB-C Headphones / Interface"
                    else -> "Wired Headphones"
                }
            }
            bluetoothOutput != null -> "Bluetooth Headphones"
            else -> "Phone Speaker"
        }

        _routeState.value = AudioRouteState(
            inputDeviceId = activeInput.deviceId,
            inputDeviceName = activeInput.displayName,
            micProfile = activeInput.profile,
            isExternalUsbMic = activeInput.isUsb,
            availableInputs = inputOptions,
            outputDeviceId = chosenOut?.id ?: 0,
            outputDeviceName = outName,
            hasHeadphonesConnected = hasHeadphones,
            isBluetoothOutput = isBt,
            supportsUnprocessed = supportsUnprocessed
        )
    }
}
