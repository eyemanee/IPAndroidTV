package com.example.iptvplayer

import org.json.JSONObject

/** Interface choisie : native (par défaut) ou web (l'ancienne, conseillée sur une TV puissante). */
object UiMode {
    var web: Boolean
        get() = Store.str("ui") == "web"
        set(v) = Store.put("ui", if (v) "web" else "native")

    private val keys = listOf("ui_title", "ui_native", "ui_web", "ui_native_sub", "ui_web_sub", "ui_crash")
    private fun of(vararg s: String): Map<String, String> = keys.zip(s.toList()).toMap()

    val texts: Map<String, Map<String, String>> = mapOf(
        "fr" to of("Interface", "Native", "Web", "Légère, pour tous les appareils", "Recommandée si ta TV est puissante", "L’interface web s’est arrêtée : retour à l’interface native."),
        "en" to of("Interface", "Native", "Web", "Lightweight, for every device", "Recommended if your TV is powerful", "The web interface stopped: back to the native interface."),
        "zh" to of("界面", "原生", "网页", "轻量，适合所有设备", "电视性能较强时推荐", "网页界面已停止，已返回原生界面。"),
        "hi" to of("इंटरफ़ेस", "नेटिव", "वेब", "हल्का, हर डिवाइस के लिए", "अगर आपका टीवी शक्तिशाली है तो अनुशंसित", "वेब इंटरफ़ेस बंद हो गया: नेटिव इंटरफ़ेस पर वापसी।"),
        "es" to of("Interfaz", "Nativa", "Web", "Ligera, para todos los dispositivos", "Recomendada si tu TV es potente", "La interfaz web se ha detenido: vuelta a la interfaz nativa."),
        "ar" to of("الواجهة", "أصلية", "ويب", "خفيفة ومناسبة لكل الأجهزة", "موصى بها إذا كان تلفازك قويًا", "توقفت واجهة الويب: تمت العودة إلى الواجهة الأصلية."),
        "bn" to of("ইন্টারফেস", "নেটিভ", "ওয়েব", "হালকা, সব ডিভাইসের জন্য", "আপনার টিভি শক্তিশালী হলে প্রস্তাবিত", "ওয়েব ইন্টারফেস বন্ধ হয়ে গেছে: নেটিভ ইন্টারফেসে ফেরা হয়েছে।"),
        "pt" to of("Interface", "Nativa", "Web", "Leve, para todos os aparelhos", "Recomendada se a sua TV for potente", "A interface web parou: de volta à interface nativa."),
        "ru" to of("Интерфейс", "Нативный", "Веб", "Лёгкий, для любых устройств", "Рекомендуется для мощного телевизора", "Веб-интерфейс остановился: возврат к нативному интерфейсу.")
    )

    fun text(k: String): String = (texts[Store.str("lang")] ?: texts.getValue("en")).getValue(k)
    fun json(): String {
        val o = JSONObject()
        texts.forEach { (l, m) -> o.put(l, JSONObject(m)) }
        return o.toString()
    }
}
