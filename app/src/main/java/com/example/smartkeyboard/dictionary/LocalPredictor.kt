package com.example.smartkeyboard.dictionary

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * تطبيع الأحرف العربية وفق سياسة موثقة (§3.5):
 *  1) تحويل الأحرف الكبيرة إلى صغيرة (لاتيني).
 *  2) إزالة التشكيل (حركات/شدة/تنوين) وعلامات المد والتطويل.
 *  3) توحيد أشكال الألف: أ إ آ ٱ ← ا
 *  4) توحيد الياء والألف المقصورة: ى ← ي
 *  5) توحيد التاء المربوطة: ة ← ه
 *  6) تحويل الأرقام العربية-الهندية إلى ASCII: ١٢٣ ← 123
 *
 * ملاحظة: هذه السياسة تُطبَّق على الكلمات المخزَّنة والمستطلَعة معاً
 * لضمان تطابق الاستعلامات.
 */
object ArabicNormalizer {

    fun normalize(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val c = when (ch) {
                in '\u064B'..'\u0652' -> continue          // تشكيل
                '\u0670' -> continue                        // أقصى صغر (superscript alef)
                '\u0640' -> continue                        // التطويل tatweel
                '\u0621' -> '\u0621'                        // همزة (تبقى كما هي)
                '\u0623', '\u0625', '\u0622', '\u0671' -> '\u0627' // أ إ آ ٱ ← ا
                '\u0649' -> '\u064A'                        // ى ← ي
                '\u0629' -> '\u0647'                        // ة ← ه
                in '٠'..'٩' -> ('0' + (ch - '٠'))          // أرقام هندية ← ASCII
                in '۰'..'۹' -> ('0' + (ch - '۰'))          // أرقام فارسية ← ASCII
                else -> ch
            }
            sb.append(c)
        }
        return sb.toString().lowercase()
    }

    /** هل الحرف حرف عربي/لاتيني صالح لكلمة؟ */
    fun isWordChar(ch: Char): Boolean =
        ch.isLetter() || ch in '\u064B'..'\u0652' || ch == '\'' || ch == '-'

    /** تقسيم نص إلى كلمات بعد التطبيع */
    fun words(text: String): List<String> =
        normalize(text)
            .split(Regex("\\s+|[^\\p{L}\\p{M}'-]+"))
            .filter { it.length >= 2 && it.any { c -> c.isLetter() } }
}

/**
 * Trie للتنبؤ بالكلمات حسب البادئة — بحث O(معطول) دون اتصال (§3.5).
 * تنفيذ خالٍ من Android ليسهل اختباره كوحدة (توصية §9).
 */
class Trie {

    private class Node {
        val children = HashMap<Char, Node>()
        var isWord = false
        var count = 0
    }

    private val root = Node()

    fun insert(word: String, count: Int = 1) {
        if (word.isEmpty()) return
        var node = root
        for (ch in word) {
            node = node.children.getOrPut(ch) { Node() }
        }
        node.isWord = true
        node.count += count
    }

    /** كلمات تبدأ بالبادئة مرتَّبة تنازلياً بالتكرار */
    fun suggest(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty()) return emptyList()
        var node = root
        for (ch in prefix) {
            node = node.children[ch] ?: return emptyList()
        }
        val results = ArrayList<Pair<String, Int>>(limit + 1)
        collect(node, StringBuilder(prefix), results)
        return results
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .take(limit)
            .map { it.first }
    }

    private fun collect(node: Node, path: StringBuilder, out: MutableList<Pair<String, Int>>) {
        if (node.isWord) out.add(path.toString() to node.count)
        for ((ch, child) in node.children) {
            path.append(ch)
            collect(child, path, out)
            path.deleteCharAt(path.length - 1)
        }
    }

    fun size(): Int {
        var n = 0
        fun walk(node: Node) {
            if (node.isWord) n++
            node.children.values.forEach { walk(it) }
        }
        walk(root)
        return n
    }

    /** إفراغ الذاكرة بالكامل (لحذف القاموس الشخصي §3.5) */
    fun clear() {
        root.children.clear()
        root.isWord = false
        root.count = 0
    }
}

/**
 * المتنبّئ المحلي: يدمج Trie وN-grams (ثنائيات) على Room (§3.5).
 * — التعلم معطَّل تلقائياً في الحقول الحساسة (تصل الخدمة إشارة العزل).
 * — يتيح حذف القاموس الشخصي بالكامل من شاشة الإعدادات.
 */
class LocalPredictor(context: Context) {

    private val db = DictionaryDatabase.get(context)
    private val trie = Trie()

    @Volatile
    private var learningEnabled = true

    @Volatile
    private var loaded = false

    /**
     * تحميل القاموس في الذاكرة مرة واحدة (أثناء بدء الإدخال).
     * الاستعلام من القاعدة على IO، وإدراج Trie على الخيط الفوقي
     * لتجنّب أي وصول متزامن غير محمي للـ Trie.
     */
    suspend fun ensureLoaded() {
        if (loaded) return
        val top = withContext(Dispatchers.IO) { db.wordDao().top(MAX_WORDS) }
        for (w in top) trie.insert(w.word, w.count)
        loaded = true
    }

    fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    /** اقتراحات بالبادئة الحالية */
    suspend fun suggestForPrefix(prefixRaw: String, limit: Int = 4): List<String> {
        val prefix = ArabicNormalizer.normalize(prefixRaw)
        if (prefix.length < 1) return emptyList()
        if (!loaded) ensureLoaded()
        // نبدأ من الذاكرة (سريع) ثم نكمل من القاعدة للكلمات غير المحمّلة
        val fromTrie = trie.suggest(prefix, limit)
        if (fromTrie.size >= limit) return fromTrie
        val fromDb = withContext(Dispatchers.IO) {
            db.wordDao().byPrefix(prefix, limit)
                .map { ArabicNormalizer.normalize(it.word) }
                .distinct()
                .filter { it.startsWith(prefix) }
        }
        return (fromTrie + fromDb).distinct().take(limit)
    }

    /** الكلمات التالية المتوقعة بعد كلمة سابقة (N-grams) */
    suspend fun suggestNextWord(previousRaw: String, limit: Int = 3): List<String> {
        val prev = ArabicNormalizer.normalize(previousRaw)
        if (prev.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            db.bigramDao().topNext(prev, limit).map { it.next }
        }
    }

    /** تعلّم نص مُلتزم به (يُستدعى عند وجود فاصل/نهاية كلمة) */
    suspend fun learnCommitted(text: String, previousWord: String?) {
        if (!learningEnabled) return
        val words = ArabicNormalizer.words(text)
        if (words.isEmpty()) return

        val prev = previousWord?.let { ArabicNormalizer.normalize(it) }
            ?.takeIf { it.isNotEmpty() }

        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            for (w in words) {
                val existing = db.wordDao().find(w)
                if (existing == null) {
                    db.wordDao().insert(WordEntity(w, 1, now))
                } else {
                    db.wordDao().increment(w, now)
                }
            }
            if (prev != null) {
                for (w in words) {
                    val inserted = db.bigramDao().insert(BigramEntity(prev = prev, next = w))
                    if (inserted == -1L) db.bigramDao().increment(prev, w)
                }
            }
        }
        // إدراج Trie على خيط المستدعي (الرئيسي) لتفادي سباقات الوصول
        for (w in words) trie.insert(w)
    }

    suspend fun wordCount(): Int = withContext(Dispatchers.IO) { db.wordDao().count() }

    /** حذف القاموس الشخصي (§3.5) */
    suspend fun clearDictionary() {
        withContext(Dispatchers.IO) {
            db.wordDao().clear()
            db.bigramDao().clear()
        }
        trie.clear()
        synchronized(this) { loaded = false }
    }

    companion object {
        private const val MAX_WORDS = 50_000
    }
}
