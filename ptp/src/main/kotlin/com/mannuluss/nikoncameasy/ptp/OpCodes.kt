package com.mannuluss.nikoncameasy.ptp

/** PTP operation codes (standard + Nikon vendor ones). */
object OpCodes {
    const val GET_DEVICE_INFO = 0x1001
    const val OPEN_SESSION = 0x1002
    const val CLOSE_SESSION = 0x1003
    const val GET_STORAGE_IDS = 0x1004
    const val GET_STORAGE_INFO = 0x1005
    const val GET_NUM_OBJECTS = 0x1006
    const val GET_OBJECT_HANDLES = 0x1007
    const val GET_OBJECT_INFO = 0x1008
    const val GET_OBJECT = 0x1009
    const val GET_THUMB = 0x100A
    const val GET_DEVICE_PROP_DESC = 0x1014
    const val GET_DEVICE_PROP_VALUE = 0x1015
    const val GET_PARTIAL_OBJECT = 0x101B

    // Nikon vendor
    const val NIKON_GET_PARTIAL_OBJECT_EX = 0x9431
    const val NIKON_ADVANCED_TRANSFER = 0x9010
    const val NIKON_GET_LARGE_THUMB = 0x90C4

    // Device properties
    const val PROP_BATTERY_LEVEL = 0x5001

    // Object formats
    const val FORMAT_ASSOCIATION = 0x3001

    // Events
    const val EVENT_OBJECT_ADDED = 0x4002
    const val EVENT_OBJECT_REMOVED = 0x4003
    const val EVENT_STORE_ADDED = 0x4004
    const val EVENT_STORE_REMOVED = 0x4005
    const val EVENT_STORE_FULL = 0x400A
    const val EVENT_STORAGE_INFO_CHANGED = 0x400C

    fun name(op: Int): String = when (op) {
        GET_DEVICE_INFO -> "GetDeviceInfo"
        OPEN_SESSION -> "OpenSession"
        CLOSE_SESSION -> "CloseSession"
        GET_STORAGE_IDS -> "GetStorageIDs"
        GET_STORAGE_INFO -> "GetStorageInfo"
        GET_OBJECT_HANDLES -> "GetObjectHandles"
        GET_OBJECT_INFO -> "GetObjectInfo"
        GET_OBJECT -> "GetObject"
        GET_THUMB -> "GetThumb"
        GET_DEVICE_PROP_VALUE -> "GetDevicePropValue"
        GET_PARTIAL_OBJECT -> "GetPartialObject"
        NIKON_ADVANCED_TRANSFER -> "Nikon.AdvancedTransfer"
        NIKON_GET_LARGE_THUMB -> "Nikon.GetLargeThumb"
        else -> "0x%04X".format(op)
    }
}

/** PTP/IP packet types. */
object PacketTypes {
    const val INIT_COMMAND_REQUEST = 1
    const val INIT_COMMAND_ACK = 2
    const val INIT_EVENT_REQUEST = 3
    const val INIT_EVENT_ACK = 4
    const val INIT_FAIL = 5
    const val OPERATION_REQUEST = 6
    const val OPERATION_RESPONSE = 7
    const val EVENT = 8
    const val START_DATA = 9
    const val DATA = 10
    const val CANCEL = 11
    const val END_DATA = 12
    const val PROBE_REQUEST = 13
    const val PROBE_RESPONSE = 14
}
