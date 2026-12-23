package app.isle.onboarding

import android.os.Build
import androidx.annotation.StringRes
import app.isle.R

/** Where phone makers hide the switches that keep an app from being stopped in the background. */
enum class PhoneMaker(@StringRes val steps: Int, private vararg val names: String) {
    SAMSUNG(R.string.battery_samsung, "samsung"),
    XIAOMI(R.string.battery_xiaomi, "xiaomi", "redmi", "poco"),
    HUAWEI(R.string.battery_huawei, "huawei", "honor"),
    OPPO(R.string.battery_oppo, "oppo", "oneplus", "realme"),
    VIVO(R.string.battery_vivo, "vivo", "iqoo"),
    ASUS(R.string.battery_asus, "asus"),
    OTHER(R.string.battery_other),
    ;

    companion object {
        fun of(manufacturer: String?): PhoneMaker {
            val name = manufacturer.orEmpty().trim().lowercase()
            return entries.firstOrNull { maker -> maker.names.any { name.startsWith(it) } } ?: OTHER
        }

        val current: PhoneMaker get() = of(Build.MANUFACTURER)
    }
}
