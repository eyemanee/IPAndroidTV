package com.example.iptvplayer

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale

/** Données de l'appli (mêmes clés et même format JSON que l'ancienne version, pour pouvoir les reprendre). */
object Store {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) { sp = c.getSharedPreferences("store", Context.MODE_PRIVATE) }

    /** Tout le stockage (clé -> texte JSON), pour l'interface web. */
    fun dump(): String {
        val o = JSONObject()
 sp.all.forEach { (k, v) -> if (v is String) o.put(k, v) }
        return o.toString()
    }
    fun has(k: String) = sp.contains(k)
    fun putRaw(k: String, json: String) = sp.edit().putString(k, json).apply()
    fun put(k: String, v: Any) = putRaw(k, if (v is String) JSONObject.quote(v) else v.toString())
    fun del(k: String) = sp.edit().remove(k).apply()
    fun delPrefix(p: String) {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith(p) }.forEach { e.remove(it) }
        e.apply()
    }

    private fun value(k: String): Any? {
        val s = sp.getString(k, null) ?: return null
        return try { JSONTokener(s).nextValue().takeIf { it != JSONObject.NULL } } catch (e: Exception) { null }
    }
    fun str(k: String, d: String = ""): String = value(k)?.toString() ?: d
    fun bool(k: String): Boolean = value(k) == true
    fun int(k: String): Int = (value(k) as? Number)?.toInt() ?: 0
    fun arr(k: String): JSONArray = value(k) as? JSONArray ?: JSONArray()
    fun obj(k: String): JSONObject = value(k) as? JSONObject ?: JSONObject()
}

/* Lecture JSON tolérante (les serveurs IPTV renvoient un peu de tout). */
fun JSONObject.s(k: String): String = if (isNull(k)) "" else optString(k)
fun JSONObject.firstOf(k: String): String {
    val v = opt(k)
    return if (v is JSONArray) (if (v.length() > 0) v.optString(0) else "") else s(k)
}
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** Langue proposée : code, nom, « Bienvenue ». */
class Lang(val c: String, val n: String, val hi: String, val loc: String)

object I18n {
    val langs = listOf(
 Lang("en", "English", "Welcome", "en-US"),
 Lang("zh", "中文（普通话）", "欢迎", "zh-CN"),
 Lang("hi", "हिन्दी", "स्वागत है", "hi-IN"),
 Lang("es", "Español", "Bienvenido", "es-ES"),
 Lang("ar", "العربية", "أهلاً وسهلاً", "ar-EG"),
 Lang("fr", "Français", "Bienvenue", "fr-FR"),
 Lang("bn", "বাংলা", "স্বাগতম", "bn-BD"),
 Lang("pt", "Português", "Bem-vindo", "pt-BR"),
 Lang("ru", "Русский", "Добро пожаловать", "ru-RU")
    )

    /* Textes de l'écran d'appairage : code, connecté */
    private val extra = mapOf(
 "fr" to listOf("Vérifie que ce code s’affiche sur ton téléphone, puis remplis le formulaire.", "Connecté à ta TV"),
 "en" to listOf("Check that this code appears on your phone, then fill in the form.", "Connected to your TV"),
 "zh" to listOf("确认手机上显示的是此代码，然后填写表单。", "已连接到你的电视"),
 "hi" to listOf("जाँचें कि यह कोड आपके फ़ोन पर दिख रहा है, फिर फ़ॉर्म भरें।", "आपके टीवी से कनेक्ट है"),
 "es" to listOf("Comprueba que este código aparece en tu móvil y rellena el formulario.", "Conectado a tu TV"),
 "ar" to listOf("تأكد من ظهور هذا الرمز على هاتفك، ثم املأ النموذج.", "متصل بتلفازك"),
 "bn" to listOf("ফোনে এই কোডটি দেখা যাচ্ছে কিনা দেখুন, তারপর ফর্মটি পূরণ করুন।", "আপনার টিভিতে সংযুক্ত"),
 "pt" to listOf("Confira se este código aparece no celular e preencha o formulário.", "Conectado à sua TV"),
 "ru" to listOf("Убедитесь, что этот код отображается на телефоне, и заполните форму.", "Подключено к телевизору")
    )

    private var data = JSONObject()
    var lang by mutableStateOf("en")
        private set
    val info: Lang get() = langs.first { it.c == lang }
    val rtl: Boolean get() = lang == "ar"

    fun init(c: Context) {
        // i18n.js sert de fichier de données : on lit uniquement l'objet I18N
        data = try {
     val s = c.assets.open("i18n.js").bufferedReader().use { it.readText() }
     JSONTokener(s.substring(s.indexOf('{', s.indexOf("const I18N")))).nextValue() as JSONObject
        } catch (e: Exception) { JSONObject() }
               UiMode.texts.forEach { (l, m) -> data.optJSONObject(l)?.let { o -> m.forEach { (k, v) -> o.put(k, v) } } }
 extra.forEach { (k, v) -> data.optJSONObject(k)?.put("pair_code", v[0])?.put("ph_conn", v[1]) }
        load()
    }

    fun load() {
        val saved = Store.str("lang")
        val sys = Locale.getDefault().language
        lang = langs.firstOrNull { it.c == saved }?.c ?: langs.firstOrNull { it.c == sys }?.c ?: "en"
    }

    fun set(c: String) { lang = c; Store.put("lang", c) }

    fun get(l: String, k: String): String {
        for (x in arrayOf(l, "en", "fr")) {
            val v = data.optJSONObject(x)?.optString(k)
     if (!v.isNullOrEmpty()) return v
        }
        return k
    }
}

/** Texte traduit ; les {x} sont remplacés par les valeurs données. */
fun t(k: String, vararg p: Pair<String, Any?>): String {
    var s = I18n.get(I18n.lang, k)
    p.forEach { s = s.replace("{" + it.first + "}", it.second.toString()) }
    return s
}
