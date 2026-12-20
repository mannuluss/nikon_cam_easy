package com.mannuluss.nikoncameasy.ptp

/** Shared contract between the PTP engine and the Android app. Keep in sync. */

data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    val deviceVersion: String,
    val serialNumber: String,
    val operationsSupported: Set<Int>,
    val eventsSupported: Set<Int>,
    val devicePropertiesSupported: Set<Int>,
)

enum class MediaKind { JPEG, RAW, VIDEO, OTHER }

data class CameraObject(
    val handle: Int,
    val storageId: Int,
    val formatCode: Int,
    val sizeBytes: Long,
    val fileName: String,
    /** PTP date string as sent by the camera, e.g. "20261220T153012". May be empty. */
    val captureDate: String,
    val thumbSizeBytes: Long,
) {
    val kind: MediaKind get() = when {
        fileName.endsWith(".NEF", true) || fileName.endsWith(".NRW", true) -> MediaKind.RAW
        fileName.endsWith(".JPG", true) || fileName.endsWith(".JPEG", true) -> MediaKind.JPEG
        fileName.endsWith(".MOV", true) || fileName.endsWith(".MP4", true) -> MediaKind.VIDEO
        else -> MediaKind.OTHER
    }

    /** Stable key used to remember which files were already downloaded. */
    val dedupKey: String get() = "$fileName|$sizeBytes|$captureDate"
}

sealed class PtpEvent {
    data class ObjectAdded(val handle: Int) : PtpEvent()
    data class ObjectRemoved(val handle: Int) : PtpEvent()
    data object StorageChanged : PtpEvent()
    data class Other(val code: Int, val params: List<Int>) : PtpEvent()
    /** Event channel or command channel died. Client is unusable afterwards. */
    data class ConnectionLost(val reason: String) : PtpEvent()
}

/** Camera answered with a non-OK response code (e.g. 0x200F AccessDenied). */
class PtpResponseException(val opcode: Int, val responseCode: Int) :
    Exception("Operación 0x%04X falló con respuesta 0x%04X (%s)".format(opcode, responseCode, ResponseCodes.name(responseCode)))

/** Transfer was cancelled through the cancel callback. */
class TransferCancelledException : Exception("Transferencia cancelada")

object ResponseCodes {
    const val OK = 0x2001
    const val ACCESS_DENIED = 0x200F
    const val DEVICE_BUSY = 0x2019
    const val SESSION_ALREADY_OPEN = 0x201E
    fun name(code: Int): String = when (code) {
        OK -> "OK"
        0x2002 -> "GeneralError"
        0x2003 -> "SessionNotOpen"
        0x2005 -> "OperationNotSupported"
        0x2009 -> "InvalidObjectHandle"
        ACCESS_DENIED -> "AccessDenied"
        DEVICE_BUSY -> "DeviceBusy"
        SESSION_ALREADY_OPEN -> "SessionAlreadyOpen"
        else -> "Unknown"
    }
}
