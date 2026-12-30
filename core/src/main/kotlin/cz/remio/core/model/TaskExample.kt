package cz.remio.core.model

/** Examples for the new task line: a random task with a random time, every one understood by the smart entry. Same texts as web/src/lib/examples.ts. */
object TaskExample {
    internal class Texts(val tasks: List<Pair<String, String>>, val times: List<String>)

    internal val cs = Texts(
        listOf(
            "Zavolat zubaři" to "#zdraví",
            "Koupit dárek mámě" to "#rodina",
            "Zaplatit nájem" to "každý měsíc #domácnost",
            "Zalít kytky" to "každé 3 dny",
            "Objednat auto do servisu" to "!!",
            "Vrátit knihy do knihovny" to "",
            "Vyzvednout balík" to "!",
            "Poslat fakturu" to "každý měsíc #práce",
            "Umýt okna" to "#domácnost",
            "Zarezervovat stůl na večeři" to "",
            "Prodloužit pojištění" to "každý rok !!",
            "Připravit prezentaci" to "#práce !!!",
            "Vyměnit filtr na vodu" to "každé 2 měsíce",
            "Zabalit na dovolenou" to "#cesty",
            "Naplánovat výlet" to "#rodina",
            "Zálohovat fotky" to "každý týden",
        ),
        listOf("zítra v 9", "zítra v 17:30", "pozítří v 10", "v pondělí v 8:30", "v úterý", "ve čtvrtek v 14", "v pátek v 16", "za 3 dny", "za 2 týdny"),
    )

    internal val en = Texts(
        listOf(
            "Call the dentist" to "#health",
            "Buy a present for mum" to "#family",
            "Pay the rent" to "every month #home",
            "Water the plants" to "every 3 days",
            "Book a car service" to "!!",
            "Return the library books" to "",
            "Pick up the parcel" to "!",
            "Send the invoice" to "every month #work",
            "Clean the windows" to "#home",
            "Reserve a table for dinner" to "",
            "Renew the insurance" to "every year !!",
            "Prepare the presentation" to "#work !!!",
            "Change the water filter" to "every 2 months",
            "Pack for the holiday" to "#travel",
            "Plan a trip" to "#family",
            "Back up photos" to "every week",
        ),
        listOf("tomorrow at 9am", "tomorrow at 5:30pm", "on Monday at 8:30am", "on Tuesday", "on Thursday at 2pm", "on Friday at 4pm", "in 3 days", "in 2 weeks"),
    )

    private var last = ""

    internal fun line(task: Pair<String, String>, time: String) = listOf(task.first, time, task.second).filter { it.isNotEmpty() }.joinToString(" ")

    /** A new example each time; never the same task twice in a row. */
    fun next(language: String): String {
        val t = if (language == "cs") cs else en
        val task = t.tasks.filter { it.first != last }.random()
        last = task.first
        return line(task, t.times.random())
    }
}
