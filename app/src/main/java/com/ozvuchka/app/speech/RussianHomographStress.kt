package com.ozvuchka.app.speech

/** Adds stress only when a nearby cue distinguishes two readings of the same spelling. */
internal object RussianHomographStress {
    private const val WINDOW = 3
    private const val VOWELS = "аеёиоуыэюя"
    private val word = Regex("""[\p{L}\p{N}+́]+(?:[-'’][\p{L}\p{N}+́]+)*""")
    private val sentenceEnd = setOf('.', '!', '?', '…', ';', '\n', '\r')
    private val explicitStress = setOf('+', STRESS_MARK)

    private class Reading(val vowel: Int, val cues: List<List<String>>) {
        constructor(vowel: Int, cues: String) : this(vowel, cues.split('|').map { it.split(' ') })

        fun matches(context: List<String>, start: Int): Boolean = cues.any { cue ->
            cue.indices.all { index ->
                val token = context.getOrNull(start + index) ?: return@all false
                val part = cue[index]
                if (part.endsWith('*')) token.startsWith(part.dropLast(1)) else token == part
            }
        }
    }

    private val readings = buildMap<String, List<Reading>> {
        fun add(forms: String, first: Int, firstCues: String, second: Int, secondCues: String) {
            val pair = listOf(Reading(first, firstCues), Reading(second, secondCues))
            for (form in forms.split(' ')) put(form, pair)
        }
        add("замок замка замку замком замке замки замкам замками замках", 0,
            "средневеков*|старинн*|рыцарск*|королевск*|феодальн*|воздушн*|каменн*|древн*",
            1, "двер*|ключ*|висяч*|кодов*|амбарн*|навесн*|врезн*|запереть|отпереть|щелк*")
        add("мука муки муке муку мукой", 0, "страшн*|адск*|невыносим*|ужасн*|творческ*|любовн*|душевн*|бесконечн*",
            1, "пшеничн*|ржан*|кукурузн*|овсян*|блин*|просеян*|мешок|килограмм*|тесто|пирог*")
        add("орган органа органу органом органе органы", 0, "внутренн*|государственн*|надзорн*|исполнительн*|пищеварен*",
            1, "трубн*|церковн*|клавишн*|органист*|зазвучал|заиграл")
        add("атлас атласа атласу атласом атласе", 0, "географическ*|анатомическ*|картограф*|карты мира",
            1, "шелков*|ткан*|отрез*|подкладк*|сшит*")
        add("дорога", 1, "проселочн*|грунтов*|извилист*|асфальтир*|мощен*",
            2, "мне память|моему сердцу|мне эта книга|каждая минута")
        add("белка", 0, "рыжая|пушистая|дупл*|скакала|грызла",
            1, "грамм*|дефицит*|усвоен*|яичного|сывороточн*")
        add("стрелки", 0, "часовые|минутные|секундные|компас*|циферблат*",
            1, "меткие|снайпер*|лучники|выстрелили|прицелились")
        add("кружки", 0, "чайные|пивные|фарфоров*|керамическ*|горячего чая",
            1, "школьные|театральные|шахматные|танцевальные|по интересам")
        add("гвоздики", 0, "железные|медные|молот*|забивал*",
            1, "алые|букет*|цветут|ароматные|бордовые")
        add("плачу", 0, "навзрыд|слезами|от горя|от обиды",
            1, "наличными|картой|за проезд|по счету|налоги|зарплату")
        add("уже", 0, "значительно чем|стал заметно|стала гораздо|намного прежнего|чем раньше",
            1, "давно|успел*|приехал*|не впервые")
        add("потом", 0, "обливался|покрылся|залитый|пропитан*",
            1, "а затем|а после|сначала|только после")
        add("пропасть", 0, "бездонн*|глубокая|отвесная|бездна|обрыв*",
            1, "без вести|бесследно|может навсегда|рисковал")
        add("пристань", 0, "речная|паромная|деревянная|пассажирская",
            1, "не надоедай|ко мне с вопросом|к нему с расспросами")
        add("село", 0, "солнце|светило|за горизонт",
            1, "горное|соседнее|крестьянское|рыбацкое|районное")
        add("вести", 0, "дурные|радостные|печальные|тревожные|получены",
            1, "за руку|переговоры|хозяйство|поводке|машину")
        add("дома", 0, "оставайтесь|ночевали|сижу|побудь|застать",
            1, "многоэтажные|кирпичные|снесли|построили|сгорели")
        add("руки", 0, "обе|вымой|поднял обе|аплодировали",
            1, "правой|левой|протез*|до локтя")
        add("ноги", 0, "обе|замерзли|подкосились|вытянул",
            1, "правой|левой|перелом*|протез*")
        add("головы", 0, "все подняли|подняли|повернули|седые",
            2, "без|темени|контура|верхней части")
        add("дела", 0, "суть|материалы|обстоятельства|в рамках",
            1, "уголовные|судебные|срочные|как твои")
        add("места", 0, "с этого|происшествия|с места|с моего",
            1, "свободные|посадочные|забронировали|призовые")
        add("слова", 0, "значение|этого|первого|каждого",
            1, "все эти|вслух|выучил|произнесенные|последние")
        add("окна", 0, "открыли|распахнули|выбили|пластиковые",
            1, "подоконник|рама|этого|возле")
        add("вина", 0, "красные|сухие|белые|игристые|марочные|коллекционные|грузинские",
            1, "доказана|признана|исключительно моя|бокал|красного|сухого|бутылк*|стакан|глоток")
        add("духи", 0, "злые|добрые|лесные|предков|нечистые",
            1, "французские|флакон*|парфюм*|надушилась")
        add("парить", 0, "в бане|веником|овощи|на пару",
            1, "в воздухе|над землей|в небесах|над облаками")
        add("хлопок", 0, "выращивали|собирали|поле|волокно|пряжа|ткань",
            1, "ладонями|громкий|раздался|выстрел*")
        add("ирис ириса ирису ирисом ирисе", 0, "расцвел|цветок|клумб*|синий",
            1, "конфета|тягучий|сливочный|разжевал")
        add("берегу", 0, "к|ко|по|крутому|отлогому|песчаному|правому|левому|противоположному",
            2, "здоровье|как зеницу|память о|своих близких")
        add("мою", 0, "руки|посуду|с мылом|ополаскиваю",
            1, "сестру|подругу|тетрадь|куртку")
        add("вырезать", 0, "одним движением|одним ударом",
            2, "продолжал*|продолжает|ежедневно|учился")
        add("насыпать", 1, "одним махом|за один раз",
            2, "продолжал*|продолжает|ежедневно|постепенно")
        add("отрезать", 1, "одним движением|единым взмахом",
            2, "продолжал*|продолжает|ежедневно|по кусочку")
        add("трусить", 0, "бояться|перед опасностью|из страха",
            1, "трусцой|по тропинке|на коне")
        add("сорока", 1, "белобока|стрекотала|птица|стрекочет",
            2, "около|более|свыше|меньше|до")
        add("большая", 0, "часть|половина|доля",
            1, "комната|собака|толпа|лужа")
        add("пили", 0, "чай|вино|воду|кофе",
            1, "пилой|ровнее|вдоль волокон")
        add("проклятый", 0, "колдуньей|ведьмой|проклятием|был проклят",
            1, "негодяй|мерзавец|идиот")
        add("окуни", 0, "ловились|клевали|пойманные",
            2, "кисть в|руку в|макни")
        add("косы", 0, "косички|заплела|белокурые",
            1, "к самой кромке|песчаной|прибрежной")
        add("полки", 0, "книжные|деревянные|крепления|пыльные",
            1, "пехотные|кавалерийские|артиллерийские")
        add("леса", 0, "опушка|опушке|гуща|глубине",
            1, "строительные|монтажные|хвойные|дремучие|лиственные|девственные")
        add("белки", 0, "рыжие|дупл*|прыгали",
            1, "яичные|взбили|аминокислот*")
        add("полы", 0, "пальто|плаща|шинели",
            1, "вымыли|паркетные|вощеные|скрипучие")
        add("еду", 0, "верхом|на поезде|на автобусе|к вокзалу",
            1, "приготовил*|разогреть|пережевыва*|заказал*")
        add("целую", 0, "неделю|тарелку|корзину|ночь напролет",
            1, "в щеку|в лоб|на прощание")
        add("кругом", 0, "очерчен*|обведен*|замкнутым",
            1, "одни деревья|было тихо|ни души")
    }

    private val cost = Reading(0, "сколько|дорого|дешево|ничего|этого|того|многого|вполне")
    private val worth = Reading(0,
        "отметить|сказать|попробовать|посмотреть|подумать|помнить|заметить|упомянуть|внимания|признать|ожидать|волноваться|соглашаться")
    private val standing = Reading(1,
        "на|у|в|во|перед|за|под|над|между|рядом|около|возле|посреди|среди|молча|неподвижно|впереди|позади|прямо|здесь|там|а сидит|а сидят")
    private val standingModifiers = setOf("все", "еще", "уже", "долго", "сейчас", "больше", "совсем")
    private val physicalSubjects = setOf("часы", "поезд", "поезда", "машина", "машины", "дом", "дома",
        "очередь", "вода", "он", "она", "они")

    fun apply(text: String): String = mark(text, acute = false)

    fun applyStyled(text: String, style: StressStyle): String = when (style) {
        StressStyle.ACUTE, StressStyle.DICTIONARY_ACUTE -> mark(text, acute = true)
        StressStyle.PLUS, StressStyle.MARKED -> apply(text)
        StressStyle.NONE -> text
    }

    private fun mark(text: String, acute: Boolean): String {
        val matches = word.findAll(text).toList()
        val keys = matches.map { it.value.lowercase().replace('ё', 'е').filterNot(explicitStress::contains) }
        val groups = IntArray(matches.size)
        for (i in 1 until matches.size) {
            val between = text.substring(matches[i - 1].range.last + 1, matches[i].range.first)
            groups[i] = groups[i - 1] + if (between.any { it in sentenceEnd }) 1 else 0
        }
        return buildString(text.length) {
            var cursor = 0
            for ((i, match) in matches.withIndex()) {
                val key = keys[i]
                if (match.value.any { it in explicitStress }) continue
                val pair = readings[key]
                if (pair == null && key != "стоит" && key != "стоят") continue
                val left = (i - 1 downTo maxOf(0, i - WINDOW)).takeWhile { groups[it] == groups[i] }.reversed().map(keys::get)
                val right = (i + 1..minOf(keys.lastIndex, i + WINDOW)).takeWhile { groups[it] == groups[i] }.map(keys::get)
                val ordinal = when {
                    pair == null -> worthOrStanding(left, right)
                    key == "берегу" && left.lastOrNull() == "на" -> 2
                    else -> nearestCue(pair, left, right)
                }
                if (ordinal == null) continue
                val vowel = key.indices.filter { key[it] in VOWELS }.getOrNull(ordinal) ?: continue
                val offset = match.range.first + vowel + if (acute) 1 else 0
                append(text, cursor, offset)
                append(if (acute) STRESS_MARK else '+')
                cursor = offset
            }
            append(text, cursor, text.length)
        }
    }

    private fun nearestCue(readings: List<Reading>, left: List<String>, right: List<String>): Int? {
        for (distance in 1..WINDOW) {
            val before = left.takeLast(distance)
            val possible = readings.filter { reading ->
                (before.size == distance && reading.matches(before, 0)) ||
                    (distance <= right.size && reading.matches(right, distance - 1))
            }
            if (possible.isNotEmpty()) return possible.map { it.vowel }.distinct().singleOrNull()
        }
        return null
    }

    private fun worthOrStanding(left: List<String>, right: List<String>): Int? {
        val hasPrice = left.indices.any { cost.matches(left, it) } || cost.matches(right, 0)
        if (hasPrice) return worth.vowel
        if (worth.matches(right, 0)) return worth.vowel
        val afterModifiers = right.indexOfFirst { it !in standingModifiers }
        if (afterModifiers >= 0 && standing.matches(right, afterModifiers)) return standing.vowel
        if (left.indices.any { standing.matches(left, it) } && left.lastOrNull() != "не") return standing.vowel
        if (left.lastOrNull() == "не" && left.none { it in physicalSubjects }) return worth.vowel
        return null
    }
}
