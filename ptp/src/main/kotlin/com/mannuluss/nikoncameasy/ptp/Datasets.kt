package com.mannuluss.nikoncameasy.ptp

/** Parsers for PTP datasets. */
internal object Datasets {

    fun parseDeviceInfo(data: ByteArray): DeviceInfo {
        val r = PtpReader(data)
        r.u16() // StandardVersion
        r.u32() // VendorExtensionID
        r.u16() // VendorExtensionVersion
        r.ptpString() // VendorExtensionDesc
        r.u16() // FunctionalMode
        val ops = r.u16Array()
        val events = r.u16Array()
        val props = r.u16Array()
        r.u16Array() // CaptureFormats
        r.u16Array() // ImageFormats
        val manufacturer = r.ptpString()
        val model = r.ptpString()
        val version = r.ptpString()
        val serial = r.ptpString()
        return DeviceInfo(
            manufacturer = manufacturer,
            model = model,
            deviceVersion = version,
            serialNumber = serial,
            operationsSupported = ops.toSet(),
            eventsSupported = events.toSet(),
            devicePropertiesSupported = props.toSet(),
        )
    }

    class ObjectInfo(
        val storageId: Int,
        val format: Int,
        val compressedSize: Long,
        val thumbSize: Long,
        val parent: Int,
        val fileName: String,
        val captureDate: String,
        val modificationDate: String,
    )

    fun parseObjectInfo(data: ByteArray): ObjectInfo {
        val r = PtpReader(data)
        val storage = r.u32()
        val format = r.u16()
        r.u16() // ProtectionStatus
        val size = r.u32L()
        r.u16() // ThumbFormat
        val thumbSize = r.u32L()
        repeat(5) { r.u32() } // ThumbPixW, ThumbPixH, ImagePixW, ImagePixH, ImageBitDepth
        val parent = r.u32()
        r.u16() // AssociationType
        r.u32() // AssociationDesc
        r.u32() // SequenceNumber
        val name = r.ptpString()
        val capture = if (r.remaining > 0) r.ptpString() else ""
        val modification = if (r.remaining > 0) r.ptpString() else ""
        return ObjectInfo(storage, format, size, thumbSize, parent, name, capture, modification)
    }

    fun parseU32Array(data: ByteArray): List<Int> = PtpReader(data).u32Array()
}
