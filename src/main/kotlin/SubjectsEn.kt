package udgu.dev.nerei.ui

object SubjectsEn {
    private val MAP: Map<String, String> = listOf(

        "Выполнение работ по профессии «Оператор по исследованию скважин»" to "Vocational training: well testing operator",
        "Выполнение работ по исследованию нефтяных и газовых скважин" to "Oil and gas well testing",
        "Выполнение работ по профессии «Исполнитель художественно-оформительских работ»" to "Vocational training: decorative artist",
        "Начальная профессиональная подготовка и введение в специальность" to "Initial professional training and introduction to the profession",
        "Разработка и реализация творческой концепции рекламного продукта" to "Developing and implementing a creative concept for advertising",
        "Математика" to "Mathematics",
        "Элементы высшей математики" to "Elements of higher mathematics",
        "Информатика" to "Computer science",
        "Физика" to "Physics",
        "Химия" to "Chemistry",
        "Биология" to "Biology",
        "География" to "Geography",
        "История" to "History",
        "История России" to "Russian history",
        "Обществознание" to "Social studies",
        "Обществознанин" to "Social studies",
        "Русский язык" to "Russian language",
        "Литература" to "Literature",
        "Культура речи" to "Speech culture",
        "Иностранный язык" to "Foreign language",
        "Иностр.язык" to "Foreign language",
        "Иностранный язык в профессиональной деятельности" to "Foreign language for professional use",
        "Иностранный язык в проф.деятельности" to "Foreign language for professional use",
        "Иностранный язык в проф.деят" to "Foreign language for professional use",
        "Иностранный язык в ПД" to "Foreign language for professional use",
        "Физическая культура" to "Physical education",
        "ФК" to "Physical education",
        "Гимнастика" to "Gymnastics",
        "Атлетическая гимнастика" to "Athletic gymnastics",
        "Атлетическая гимностика" to "Athletic gymnastics",
        "Плавание" to "Swimming",
        "Подвижные игры" to "Outdoor games",
        "Основы биомеханики" to "Basics of biomechanics",
        "Безопасность жизнедеятельности" to "Life safety",
        "БЖД" to "Life safety",
        "ОБЗР" to "Basics of security and homeland defense",
        "ОБиЗР" to "Basics of security and homeland defense",
        "Основы философии" to "Basics of philosophy",
        "Психология общения" to "Psychology of communication",
        "Психология делового общения" to "Business communication psychology",
        "Соблюдение норм этики делового общения" to "Business communication ethics",
        "Основы финансовой грамотности" to "Financial literacy",
        "Основы финанасовой грамотности" to "Financial literacy",
        "Основы фин грамотности" to "Financial literacy",
        "Основы бережливого производства" to "Lean production basics",
        "Основы предпринимательства" to "Entrepreneurship basics",
        "Эффективное поведение на рынке труда" to "Effective behaviour on the labour market",
        "Эфф-ое поведение на рынке труда" to "Effective behaviour on the labour market",
        "ЭП на рынке труда" to "Effective behaviour on the labour market",
        "Экологические основы природопользования" to "Ecological basics of nature management",
        "ЭОП" to "Ecological basics of nature management",
        "ЭО природ-ия" to "Ecological basics of nature management",
        "Охрана труда" to "Occupational safety",
        "Введение в специальность" to "Introduction to the specialty",
        "Введение в специальность: общие компетенции профессионала" to "Introduction to the specialty: general competencies",
        "Введение в специальность:общие комп профессионала" to "Introduction to the specialty: general competencies",
        "Метрология и стандартизация" to "Metrology and standardization",
        "Материаловедение" to "Materials science",
        "Техническая механика" to "Technical mechanics",
        "Инженерная графика" to "Engineering graphics",
        "ИГ" to "Engineering graphics",
        "Электротехника" to "Electrical engineering",
        "Электротехника и электроника" to "Electrical engineering and electronics",
        "Основы электротехники" to "Basics of electrical engineering",
        "Здание и сооружение" to "Buildings and structures",
        "Геология" to "Geology",
        "Экономика организации" to "Business economics",
        "Экономика отрасли" to "Industry economics",
        "Менеджмент" to "Management",
        "Маркетинг" to "Marketing",
        "Логистика" to "Logistics",
        "Туризм" to "Tourism",
        "Информационные технологии в профессиональной деятельности" to "IT in professional activity",
        "Информационные технологии в проф.деят" to "IT in professional activity",
        "ИТ в проф.деятельности" to "IT in professional activity",
        "ИТ в ПД" to "IT in professional activity",
        "ИТвПД" to "IT in professional activity",
        "Прикладные компьютерные программы в профессиональной деятельности" to "Applied software for professional activity",
        "Математические методы решения прикладных профессиональных задач" to "Mathematical methods for applied professional problems",
        "Метаматематические методы решения прикладных профессиональных задач" to "Mathematical methods for applied professional problems",
        "Метаматематические методы решения проф.задач" to "Mathematical methods for professional problems",
        "Математичские методы решения проф.задач" to "Mathematical methods for professional problems",
        "Документационное обеспечение управления" to "Records management",
        "Документационное обеспечение деятельности" to "Records management",
        "Изучение основ делопроизводства" to "Basics of office work",
        "Зачет Информатика" to "Credit test: Computer science",

        "Архитектура аппаратных средств" to "Computer hardware architecture",
        "Операционные системы" to "Operating systems",
        "Операционные системы и среды" to "Operating systems and environments",
        "Компьютерные сети" to "Computer networks",
        "Базы данных" to "Databases",
        "Основы проектирования баз данных" to "Database design basics",
        "Основы проектирования БД" to "Database design basics",
        "ОП баз данных" to "Database design basics",
        "Основы теории информации" to "Basics of information theory",
        "Технология физического уровня передачи данных" to "Physical layer data transmission",
        "Организация, принципы построения и функционирования КС" to "Computer network design and operation",
        "Организация, принипы построения и функционирования КС" to "Computer network design and operation",
        "ОППиФКС" to "Computer network design and operation",
        "Программное обеспечение КС" to "Computer network software",
        "ПО КС" to "Computer network software",
        "Безопасность КС" to "Computer network security",
        "Организация администрирования КС" to "Computer network administration",
        "Эксплуатация объектов СИ" to "Operation of network infrastructure",

        "Эксплуатация НиГМ" to "Oil and gas field operation",
        "Организация работ по добыче нефти и газа" to "Oil and gas production operations",
        "Организация работ по ДНиГ" to "Oil and gas production operations",
        "Организация работ по ДНиГа" to "Oil and gas production operations",
        "Обеспечение технологического процесса РНГиМ" to "Oil and gas field process support",
        "Основы организации и планирования производственных работ на нефтяных и газовых месторождениях" to "Planning of production work at oil and gas fields",
        "ООи ПП работ на НиГМ" to "Planning of production work at oil and gas fields",
        "Выполнение работ по профессии \"Оператор по добыче нефти и газа\"" to "Practice: oil and gas production operator",
        "Выполнение работ по профессии \"ОДНиГ\"" to "Practice: oil and gas production operator",
        "Пожарно-тактическая подготовка" to "Fire tactics training",
        "Пожарно-так-ая подготовка" to "Fire tactics training",
        "Пожарно-так-кая подготовка" to "Fire tactics training",
        "Пожарно-профилактическая подготовка" to "Fire prevention training",
        "Пожарно-проф-ая подготовка" to "Fire prevention training",
        "Пожарно-техническая подготовка" to "Fire engineering training",
        "Правовые основы деятельности в ООПБ" to "Legal basics of fire safety work",
        "Экономические аспекты обеспечения ПБ" to "Economics of fire safety",

        "Дизайн-проектирование" to "Design engineering",
        "Рисунок с основами перспективы" to "Drawing and perspective",
        "Рисунок с основами перрспективы" to "Drawing and perspective",
        "Живопись с основами цветоведения" to "Painting and color theory",
        "Основы черчения и начертательной геометрии" to "Drafting and descriptive geometry",
        "Основы шрифтовой композиции" to "Type composition basics",
        "Основы выполнения графических работ" to "Graphic work basics",
        "Основы проектной и ком.графики" to "Design and computer graphics basics",
        "Основы конструкторско-технологического обеспечения" to "Design and production engineering basics",
        "Выполнение художественно-констр. проектов в материале" to "Making design projects in material",
        "Выплнение художественно-констр. проектов в материале" to "Making design projects in material",
        "Менеджмент и экономические основы рекламной деятельности" to "Management and economics of advertising",
        "Основы связей с общественностью" to "Public relations basics",
        "Разработка творческой концепции рекламного продукта" to "Creative concept of an advertising product",
        "Разработка и реал тв кон" to "Creative concept of an advertising product",
        "Художественное проектирование рек.продукта" to "Art design of an advertising product",
        "Производство рекламного продукта" to "Advertising production",
        "Призводство рекламного продукта" to "Advertising production",
        "Организация и проведение рекламных и КК" to "Advertising and communication campaigns",
        "Стратегия и тактика рекламных пиаркомпаний" to "Strategy and tactics of PR campaigns",
        "Интернет реклама" to "Online advertising",
        "Цифровой маркетинг" to "Digital marketing",
        "Технология интернет-маркетинга" to "Internet marketing",
        "Реклама в туризме" to "Advertising in tourism",
        "Историко-культурный туризм" to "Historical and cultural tourism",
        "Туристско-рекреационное ресурсоведение" to "Tourist and recreational resources",
        "Сервисная деятельность в туризме и гостеприимстве" to "Services in tourism and hospitality",
        "Предоставление турагентских услуг" to "Travel agency services",
        "Предоставление туроператорских услуг" to "Tour operator services",
        "Предоставление тураператторских услуг" to "Tour operator services",
        "Технология проектирования и реализации экскурсионных услуг" to "Design and delivery of excursion services",

        "Теория государства и права" to "Theory of state and law",
        "ТГП" to "Theory of state and law",
        "Конституционное право" to "Constitutional law",
        "Конституционное право России" to "Constitutional law of Russia",
        "Конституционное право Рссии" to "Constitutional law of Russia",
        "Административное право" to "Administrative law",
        "Муниципальное право" to "Municipal law",
        "Гражданское право" to "Civil law",
        "Гражданнское право" to "Civil law",
        "Гражданское право и процесс" to "Civil law and procedure",
        "Семейное право" to "Family law",
        "Жилищное право" to "Housing law",
        "Экологическое право" to "Environmental law",
        "Уголовное право" to "Criminal law",
        "Уголовный процесс" to "Criminal procedure",
        "Криминалистика" to "Forensic science",
        "Исполнительное производство" to "Enforcement proceedings",
        "Правоохранительные и судебные органы" to "Law enforcement and judicial bodies",
        "Судоустройство и правоохранительные органы" to "Judicial system and law enforcement bodies",
        "Деятельность ОВД" to "Work of internal affairs bodies",
        "Основы управления в правоохранительных органах" to "Management in law enforcement",
        "Основы управление в правоохранительных органах" to "Management in law enforcement",
        "Огневая подготовка" to "Firearms training",
        "Тактико-специальная подготовка" to "Tactical and special training",
        "Информационные технологии в юридической деятельности" to "IT in legal practice",
        "Правовое обеспечение профдеятельности" to "Legal support of professional activity",
        "Правовые основы" to "Legal basics",
        "Правовые основы проф.д" to "Legal basics of professional activity",

        "Основы бух учета" to "Accounting basics",
        "Практические основы бухгалтерского учета активов организации и источников их формирования" to "Accounting for assets and their sources",
        "Организация расчетов с бюджетами бюджетной системы Российской Федерации" to "Settlements with the budgets of the Russian Federation",
        "Финансы, налоги и налогообложение" to "Finance and taxation",
        "Экономика и основы анализа финансово-хозяйственной деятельности торговой организации" to "Economics and financial analysis of a trading company",
        "Автоматизация торгово-технологических процессов" to "Automation of trade processes",
        "Организация торгово-сбытовой деятельности на внутреннем и внешнем рынках" to "Sales on domestic and foreign markets",
        "Технология продаж" to "Sales technology",
        "Технология продаж потребительских товаров и координация работы с клиентами" to "Consumer goods sales and customer relations",
        "Поведение потребителей" to "Consumer behaviour",
        "МДК 01.02 Организация и осуществление продаж" to "MDK 01.02 Organization of sales",
        "МДК 03.01 Основы товароведения" to "MDK 03.01 Basics of merchandise science",
        "МДК 03.02 Товароведение потребительских товаров" to "MDK 03.02 Consumer goods science",
        "МДК 03.03 Оценка качества и основы экспертизы потребительских товаров" to "MDK 03.03 Quality assessment of consumer goods",
    ).associate { (ru, en) -> norm(ru) to en }

    private val BY_LENGTH = MAP.keys.sortedByDescending { it.length }

    private fun isKeyChar(ch: Char) = ch.isLetterOrDigit()

    private fun norm(s: String): String = buildString {
        for (ch in s.lowercase()) if (isKeyChar(ch)) append(if (ch == 'ё') 'е' else ch)
    }

    private val LEAD = Regex("""^\s*((?:[СсВв]{1,2}\s*)?\d{1,2}[.:,]\s?\d{1,2}(?:\s*,\s*\d{1,2}[.:,]\s?\d{1,2})*\s*|\d{4}\s*)""")

    fun translate(subject: String): String {
        if (subject.isBlank()) return subject
        val m = LEAD.find(subject)
        val lead = m?.value ?: ""
        val rest = subject.substring(lead.length)
        val en = translateName(rest) ?: return subject
        val leadEn = lead.trim().let { l ->
            when {
                l.isEmpty() -> ""
                l.first() in "Сс" -> "From " + timeOrDate(l.trimStart('С', 'с').trim())
                l.first() in "Вв" -> "At " + timeOrDate(l.drop(1).trim())
                else -> l
            }
        }

        return if (leadEn.isEmpty() || Regex("""\d{4}""").matches(leadEn)) en else "$leadEn $en"
    }

    private fun timeOrDate(v: String): String {
        val p = v.split('.', ':', ',').map { it.trim() }
        return if (p.size == 2 && (p[1].toIntOrNull() ?: 0) > 12) "${p[0]}:${p[1]}" else v
    }

    private fun translateName(s: String): String? {
        val n = norm(s)
        if (n.isEmpty()) return null
        MAP[n]?.let { return it }

        for (k in BY_LENGTH) {
            if (k.length < 4 || !n.startsWith(k)) continue

            var count = 0
            var i = 0
            while (i < s.length && count < k.length) { if (isKeyChar(s[i])) count++; i++ }
            if (i < s.length && s[i].isLetter()) continue
            val tail = s.substring(i).trim()
            return if (tail.isEmpty()) MAP[k] else MAP[k] + " " + tail
        }
        return null
    }
}
