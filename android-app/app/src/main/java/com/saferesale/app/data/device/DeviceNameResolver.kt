package com.saferesale.app.data.device

import android.content.Context
import android.os.Build
import android.provider.Settings

object DeviceNameResolver {

    /**
     * Attempts to resolve the human-friendly marketing/consumer name of the device
     * (e.g. "Redmi 12 5G", "Galaxy S23", "Pixel 8"), instead of raw internal regulatory
     * model numbers (e.g. "23076RN4BI", "SM-S911B").
     */
    fun resolveMarketName(context: Context? = null): String {
        // 1. Check known OEM system properties for marketing name (Xiaomi, OnePlus, Oppo, Vivo, Realme, Motorola)
        getSystemPropertyMarketName()?.let { return it }

        // 2. Check Android Settings.Global for device_name (standard on MIUI/HyperOS, Samsung, Pixel)
        if (context != null) {
            getSettingsDeviceName(context)?.let { return it }
        }

        // 3. Match against known hardware model codes / codenames
        matchKnownModelCodes()?.let { return it }

        // 4. Fallback: If Build.MODEL already contains spaces or recognizable brand words, format it
        val rawModel = Build.MODEL.trim()
        val mfr = Build.MANUFACTURER.trim()
        return if (rawModel.contains(mfr, ignoreCase = true)) {
            rawModel
        } else {
            "$mfr $rawModel"
        }
    }

    private fun getSystemPropertyMarketName(): String? {
        val propKeys = listOf(
            "ro.product.marketname",
            "ro.product.odm.marketname",
            "ro.product.vendor.marketname",
            "ro.vendor.oplus.market.name",
            "ro.vivo.market.name",
            "ro.config.marketing_name",
            "ro.product.model.marketname"
        )
        try {
            val clazz = Class.forName("android.os.SystemProperties")
            val getMethod = clazz.getMethod("get", String::class.java)
            for (key in propKeys) {
                val value = (getMethod.invoke(null, key) as? String)?.trim()
                if (!value.isNullOrBlank() && !value.equals("unknown", ignoreCase = true)) {
                    return value
                }
            }
        } catch (_: Throwable) {}
        return null
    }

    private fun getSettingsDeviceName(context: Context): String? {
        try {
            val name1 = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.trim()
            if (isValidDeviceName(name1)) return name1
        } catch (_: Throwable) {}

        try {
            val name2 = Settings.Global.getString(context.contentResolver, "device_name")?.trim()
            if (isValidDeviceName(name2)) return name2
        } catch (_: Throwable) {}

        try {
            val name3 = Settings.Secure.getString(context.contentResolver, "bluetooth_name")?.trim()
            if (isValidDeviceName(name3)) return name3
        } catch (_: Throwable) {}

        return null
    }

    private fun isValidDeviceName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase().trim()
        if (lower in listOf("android", "phone", "unknown", "localhost", "my phone", "device", "mobile")) return false
        return true
    }

    private fun matchKnownModelCodes(): String? {
        val model = Build.MODEL.trim().lowercase()
        val device = Build.DEVICE.trim().lowercase()

        // Xiaomi / Redmi / POCO
        if (model.contains("23076rn4b") || device == "sky") return "Redmi 12 5G"
        if (model.contains("23076pc4b")) return "POCO M6 Pro 5G"
        if (model.contains("23053rn02")) return "Redmi 12 4G"
        if (model.contains("23100rn82")) return "Redmi 13C"
        if (model.contains("23106rn0d")) return "Redmi 13C 5G"
        if (model.contains("22111317") || model.contains("23021raa2")) return "Redmi Note 12"
        if (model.contains("22101316")) return "Redmi Note 12 Pro"
        if (model.contains("2312dran8")) return "Redmi Note 13 5G"
        if (model.contains("2312dra50")) return "Redmi Note 13 Pro 5G"
        if (model.contains("23090ra98")) return "Redmi Note 13 Pro+ 5G"
        if (model.contains("22071219")) return "Redmi 11 Prime"
        if (model.contains("21061119")) return "Redmi 10"
        if (model.contains("2201117")) return "Redmi Note 11"
        if (model.contains("2201116")) return "Redmi Note 11 Pro"
        if (model.contains("2311drk48")) return "POCO X6 Pro"
        if (model.contains("22101320")) return "POCO X5 Pro"
        if (model.contains("23127pn0c")) return "Xiaomi 14"
        if (model.contains("2210132")) return "Xiaomi 13 Pro"
        if (model.contains("2201122")) return "Xiaomi 12 Pro"

        // Samsung S-Series
        if (model.contains("sm-s928")) return "Galaxy S24 Ultra"
        if (model.contains("sm-s926")) return "Galaxy S24+"
        if (model.contains("sm-s921")) return "Galaxy S24"
        if (model.contains("sm-s918")) return "Galaxy S23 Ultra"
        if (model.contains("sm-s916")) return "Galaxy S23+"
        if (model.contains("sm-s911")) return "Galaxy S23"
        if (model.contains("sm-s908")) return "Galaxy S22 Ultra"
        if (model.contains("sm-s906")) return "Galaxy S22+"
        if (model.contains("sm-s901")) return "Galaxy S22"
        if (model.contains("sm-s711")) return "Galaxy S23 FE"
        if (model.contains("sm-g990")) return "Galaxy S21 FE"

        // Samsung A/F/M Series
        if (model.contains("sm-a556")) return "Galaxy A55 5G"
        if (model.contains("sm-a356")) return "Galaxy A35 5G"
        if (model.contains("sm-a256")) return "Galaxy A25 5G"
        if (model.contains("sm-a156")) return "Galaxy A15 5G"
        if (model.contains("sm-a146")) return "Galaxy A14 5G"
        if (model.contains("sm-a145")) return "Galaxy A14"
        if (model.contains("sm-f156")) return "Galaxy F15 5G"
        if (model.contains("sm-f546")) return "Galaxy F54 5G"
        if (model.contains("sm-m156")) return "Galaxy M15 5G"
        if (model.contains("sm-m346")) return "Galaxy M34 5G"
        if (model.contains("sm-m546")) return "Galaxy M54 5G"

        // OnePlus
        if (model.contains("cph2449") || model.contains("cph2451")) return "OnePlus 11"
        if (model.contains("cph2585") || model.contains("cph2583")) return "OnePlus 12"
        if (model.contains("cph2487")) return "OnePlus Nord CE 3 Lite"
        if (model.contains("cph2413")) return "OnePlus 10T"

        return null
    }
}
