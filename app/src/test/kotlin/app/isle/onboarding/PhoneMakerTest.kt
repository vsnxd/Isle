package app.isle.onboarding

import org.junit.Test
import kotlin.test.assertEquals

class PhoneMakerTest {

    @Test
    fun `makers and their other brands get the right help`() {
        val expected = mapOf(
            "samsung" to PhoneMaker.SAMSUNG, "Xiaomi" to PhoneMaker.XIAOMI, "Redmi" to PhoneMaker.XIAOMI, "POCO" to PhoneMaker.XIAOMI,
            "HUAWEI" to PhoneMaker.HUAWEI, "HONOR" to PhoneMaker.HUAWEI, "OPPO" to PhoneMaker.OPPO, "OnePlus" to PhoneMaker.OPPO,
            "realme" to PhoneMaker.OPPO, "vivo" to PhoneMaker.VIVO, "asus" to PhoneMaker.ASUS,
            "Google" to PhoneMaker.OTHER, "" to PhoneMaker.OTHER, null to PhoneMaker.OTHER,
        )
        for ((name, maker) in expected) assertEquals(maker, PhoneMaker.of(name), "$name")
    }
}
