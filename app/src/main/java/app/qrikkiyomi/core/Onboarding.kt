package app.qrikkiyomi.core

/** What the user said troubles them most. It changes what they see first. */
enum class OnboardingFocus { READ, COUNT, UNDECIDED }

/** The first-run pages, in order. The page map is docs/ONBOARDING.md. */
enum class OnboardingPage {
    HOOK, CHOICE, MATCH, IDENTITY, VALUE_FIRST, VALUE_SECOND, TRY, TRY_RESULT,
    STEP_POINT, STEP_TELL, STEP_OPEN, HOPE, START;

    /** Pages left by answering, not by swiping past them. */
    val needsAnswer: Boolean get() = this == CHOICE || this == TRY
}

/**
 * One page's words. Long titles carry their own line break, so no line is
 * left with one or two characters. [spoken] is the title for screen readers.
 */
data class OnboardingText(
    val title: String,
    val note: String? = null,
    val spoken: String = title.replace("\n", ""),
)

object Onboarding {
    /** Raise it when the pages change enough for everyone to see them again. */
    const val VERSION = 1

    /** The code count of the try-out page. */
    const val TRY_CODES = 6

    /** The two value pages: the one that answers the user's trouble first. */
    fun showsCount(page: OnboardingPage, focus: OnboardingFocus?): Boolean =
        (page == OnboardingPage.VALUE_FIRST) == (focus == OnboardingFocus.COUNT)

    fun text(page: OnboardingPage, focus: OnboardingFocus?): OnboardingText = when (page) {
        OnboardingPage.HOOK -> OnboardingText("かざせば、\n数え終わっている")
        OnboardingPage.CHOICE -> OnboardingText("いちばん困っているのは、\nどれですか")
        OnboardingPage.MATCH -> when (focus) {
            OnboardingFocus.READ ->
                OnboardingText("1つずつ読むのが面倒なら、\nぴったりです", "写ったコードを、まとめて読みます")
            OnboardingFocus.COUNT ->
                OnboardingText("件数が分からなくなるなら、\nぴったりです", "読むたびに、アプリが数えます")
            else -> OnboardingText("まずは1回、\n試してみましょう", "使いながら決めて大丈夫です")
        }
        OnboardingPage.IDENTITY -> OnboardingText("まとめて読んで、\n数える道具です")
        OnboardingPage.VALUE_FIRST, OnboardingPage.VALUE_SECOND ->
            if (showsCount(page, focus)) {
                OnboardingText("読んだ件数が、\nひと目でわかる", "「連続スキャン」で、次々と読めます")
            } else {
                OnboardingText("写真の中のコードも、\nまとめて読める")
            }
        OnboardingPage.TRY -> OnboardingText("スマホを動かして、\nかざしてみよう")
        OnboardingPage.TRY_RESULT -> OnboardingText("${TRY_CODES}件を、1回で読めました")
        OnboardingPage.STEP_POINT ->
            OnboardingText("1. かざす", "いくつ写っていても大丈夫です", "使い方の1つめ、かざす")
        OnboardingPage.STEP_TELL ->
            OnboardingText("2. 見分ける", "画面と一覧の番号は、同じものです", "使い方の2つめ、見分ける")
        OnboardingPage.STEP_OPEN ->
            OnboardingText("3. 開く", "番号を押すと、中身が見られます", "使い方の3つめ、開く")
        OnboardingPage.HOPE -> OnboardingText("受付も棚卸しも、これ1台で")
        OnboardingPage.START ->
            OnboardingText("手元の商品を、\nかざしてみよう", "カメラの映像は、端末の外に送りません")
    }

    val choicePraise = listOf(
        "ありがとうございます。それに合わせて案内します",
        "わかりました。そこから案内します",
        "教えてくれて助かります",
    )
    val tryPraise = listOf(
        "その動きで合っています",
        "うまくかざせました",
        "本番も、同じ動きです",
    )
    val startPraise = listOf(
        "準備はこれで終わりです",
        "ここまで見てくれて、ありがとうございます",
        "あとは、かざすだけです",
    )

    /** A line from [options] that is not [last]. */
    fun praise(options: List<String>, last: String?): String =
        options[(options.indexOf(last) + 1) % options.size]
}

/**
 * The progress dots: at most five are visible, so nobody counts the pages.
 * The window follows the current page and stops at both ends.
 */
object DotWindow {
    const val SIZE = 5

    fun start(page: Int, total: Int): Int = (page - 2).coerceIn(0, (total - SIZE).coerceAtLeast(0))
}
