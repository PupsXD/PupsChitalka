package com.ozvuchka.app.speech

import org.junit.Assert.assertEquals
import org.junit.Test

/** The homograph layer: a reading is chosen only when the neighbouring words name it. */
class RussianHomographStressTest {
    private fun marked(text: String) = RussianHomographStress.apply(text)

    @Test
    fun aCastleIsNotALock() {
        assertEquals("На холме стоял средневековый з+амок.", marked("На холме стоял средневековый замок."))
        assertEquals("Он повесил на дверь зам+ок.", marked("Он повесил на дверь замок."))
        // No sign of either reading: the model's dictionary keeps its answer.
        assertEquals("Замок был большой.", marked("Замок был большой."))
    }

    @Test
    fun aPriceIsNotAStandingPerson() {
        assertEquals("Сколько ст+оит эта книга?", marked("Сколько стоит эта книга?"))
        assertEquals("Сколько ст+оит в магазине эта книга?", marked("Сколько стоит в магазине эта книга?"))
        assertEquals("На полке сто+ит книга.", marked("На полке стоит книга."))
        assertEquals("Ему не ст+оит соглашаться.", marked("Ему не стоит соглашаться."))
        assertEquals("Он сто+ит у окна.", marked("Он стоит у окна."))
        assertEquals("Он не сто+ит на месте.", marked("Он не стоит на месте."))
        assertEquals("Эту книгу ст+оит посмотреть.", marked("Эту книгу стоит посмотреть."))
    }

    @Test
    fun tormentIsNotFlour() {
        assertEquals("Пшеничная мук+а лежала в мешке.", marked("Пшеничная мука лежала в мешке."))
        assertEquals("Это была страшная м+ука.", marked("Это была страшная мука."))
        assertEquals("Мука лежала на полке.", marked("Мука лежала на полке."))
    }

    @Test
    fun inflectedFormsPlaceStressOnTheirActualVowel() {
        assertEquals("\u0414\u0432\u0435\u0440\u044c \u0437\u0430\u043c\u043a+\u0430.", marked("\u0414\u0432\u0435\u0440\u044c \u0437\u0430\u043c\u043a\u0430."))
        assertEquals("\u041a \u043a\u043b\u044e\u0447\u0443 \u0437\u0430\u043c\u043a+\u0443.", marked("\u041a \u043a\u043b\u044e\u0447\u0443 \u0437\u0430\u043c\u043a\u0443."))
        assertEquals("\u0421\u0442\u0435\u043d\u044b \u0441\u0442\u0430\u0440\u0438\u043d\u043d\u043e\u0433\u043e \u0437+\u0430\u043c\u043a\u0430.", marked("\u0421\u0442\u0435\u043d\u044b \u0441\u0442\u0430\u0440\u0438\u043d\u043d\u043e\u0433\u043e \u0437\u0430\u043c\u043a\u0430."))
        assertEquals("\u041a \u0441\u0442\u0430\u0440\u0438\u043d\u043d\u043e\u043c\u0443 \u0437+\u0430\u043c\u043a\u0443.", marked("\u041a \u0441\u0442\u0430\u0440\u0438\u043d\u043d\u043e\u043c\u0443 \u0437\u0430\u043c\u043a\u0443."))
        assertEquals("\u041f\u0448\u0435\u043d\u0438\u0447\u043d\u043e\u0439 \u043c\u0443\u043a+\u043e\u0439.", marked("\u041f\u0448\u0435\u043d\u0438\u0447\u043d\u043e\u0439 \u043c\u0443\u043a\u043e\u0439."))
        assertEquals("\u0421\u0442\u0440\u0430\u0448\u043d\u043e\u0439 \u043c+\u0443\u043a\u043e\u0439.", marked("\u0421\u0442\u0440\u0430\u0448\u043d\u043e\u0439 \u043c\u0443\u043a\u043e\u0439."))
    }

    @Test
    fun theReadersOwnStressIsNeverOverwritten() {
        assertEquals("На двери висел зам+ок.", marked("На двери висел зам+ок."))
        assertEquals("Сколько ст+оит эта книга?", marked("Сколько ст+оит эта книга?"))
    }

    @Test
    fun aWordWithNoHomographIsLeftAlone() {
        assertEquals("Он открыл дверь и вошёл в дом.", marked("Он открыл дверь и вошёл в дом."))
        assertEquals("", marked(""))
    }

    @Test
    fun literaryHomographsUseTheMeaningOfNearbyWords() {
        val pairs = listOf(
            "Внутренний +орган" to "Церковный орг+ан",
            "Географический +атлас" to "Шёлковый атл+ас",
            "Грунтовая дор+ога" to "Ты дорог+а моему сердцу",
            "Рыжая б+елка" to "Дефицит белк+а",
            "Минутные стр+елки" to "Меткие стрелк+и",
            "Фарфоровые кр+ужки" to "Театральные кружк+и",
            "Медные гв+оздики" to "Алые гвозд+ики",
            "Пл+ачу навзрыд" to "Плач+у картой",
            "Проём стал заметно +уже" to "Уж+е давно",
            "Обливался п+отом" to "Сначала замолчи, пот+ом спроси",
            "Бездонная пр+опасть" to "Проп+асть без вести",
            "Речная пр+истань" to "Не надоедай, прист+ань",
            "Солнце с+ело" to "Горное сел+о",
            "Радостные в+ести" to "Вест+и за руку",
            "Оставайтесь д+ома" to "Кирпичные дом+а",
            "Обе р+уки" to "Протез рук+и",
            "Обе н+оги" to "Перелом ног+и",
            "Подняли г+оловы" to "Без голов+ы",
            "Суть д+ела" to "Уголовные дел+а",
            "С этого м+еста" to "Свободные мест+а",
            "Значение сл+ова" to "Все эти слов+а",
            "Открыли +окна" to "Рама окн+а",
            "Красные в+ина" to "Бокал вин+а",
            "Сухие в+ина" to "Вин+а доказана",
            "Лесные д+ухи" to "Французские дух+и",
            "П+арить веником" to "Пар+ить над облаками",
            "Выращивали хл+опок" to "Хлоп+ок ладонями",
            "Расцвёл +ирис" to "Сливочный ир+ис",
            "К песчаному б+ерегу" to "На берег+у",
            "По крутому б+ерегу" to "Берег+у здоровье",
            "М+ою посуду" to "Мо+ю сестру",
            "В+ырезать одним движением" to "Продолжал вырез+ать",
            "Нас+ыпать одним махом" to "Продолжал насып+ать",
            "Отр+езать единым взмахом" to "Продолжал отрез+ать",
            "П+или кофе" to "Пил+и вдоль волокон",
            "Пр+оклятый ведьмой" to "Прокл+ятый негодяй",
            "Около сорок+а" to "Сор+ока стрекотала",
            "Пойманные +окуни" to "Окун+и кисть в краску",
            "Книжные п+олки" to "Пехотные полк+и",
            "Ц+елую неделю" to "Цел+ую в щёку",
        )
        for ((first, second) in pairs) {
            for (expected in listOf(first, second)) {
                val text = "$expected.".replace("+", "")
                assertEquals(text, "$expected.", marked(text))
            }
        }
    }

    @Test
    fun nearbyCuesBeatDistantCuesAndCannotCrossSentenceBoundaries() {
        assertEquals("Ключ лежит около древнего з+амка.", marked("Ключ лежит около древнего замка."))
        assertEquals("Дверь тихо скрипит, зам+ок открыт.", marked("Дверь тихо скрипит, замок открыт."))
        assertEquals("Дверь очень громко снова скрипит, замок открыт.",
            marked("Дверь очень громко снова скрипит, замок открыт."))
        assertEquals("Дверь. Замок был большой!", marked("Дверь. Замок был большой!"))
        assertEquals("Древний дверной зам+ок.", marked("Древний дверной замок."))
        assertEquals("Дверной замок древний.", marked("Дверной замок древний."))
    }

    @Test
    fun yoNegationAndStylesRespectExplicitStress() {
        assertEquals("Щёлкнул зам+ок.", marked("Щёлкнул замок."))
        assertEquals("Не сто+ит на месте.", marked("Не стоит на месте."))
        assertEquals("Не сто+ит, а сидит.", marked("Не стоит, а сидит."))
        assertEquals("Не ст+оит волноваться.", marked("Не стоит волноваться."))
        assertEquals("Часы не стоят.", marked("Часы не стоят."))
        assertEquals("Не сто+ит уже на месте.", marked("Не стоит уже на месте."))
        assertEquals("Я берегу на память кольцо.", marked("Я берегу на память кольцо."))
        assertEquals("Дверной з+амок, а древний замо́к.", marked("Дверной з+амок, а древний замо́к."))
        assertEquals("Древний за́мок.", RussianHomographStress.applyStyled("Древний замок.", StressStyle.ACUTE))
        assertEquals("Щёлкнул замо́к.", RussianHomographStress.applyStyled("Щёлкнул замок.", StressStyle.DICTIONARY_ACUTE))
        assertEquals("Древний замо́к.", RussianHomographStress.applyStyled("Древний замо́к.", StressStyle.DICTIONARY_ACUTE))
        assertEquals("Древний замок.", RussianHomographStress.applyStyled("Древний замок.", StressStyle.NONE))
    }
}
