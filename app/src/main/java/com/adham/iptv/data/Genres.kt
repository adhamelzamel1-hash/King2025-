package com.adham.iptv.data

object Genres {

    private val diacritics = Regex("[\\u064B-\\u0652\\u0670]")
    private val junk = Regex("[^\\p{L}\\p{N}& ]")
    private val spaces = Regex("\\s+")

    private val labels: Map<String, String> = HashMap<String, String>(512).apply {
        fun add(label: String, vararg keys: String) {
            for (k in keys) put(norm(k), label)
        }

        add(
            "أكشن",
            "action", "aksiyon", "ação", "acao", "azione", "アクション", "حركة", "اکشن"
        )
        add(
            "أكشن ومغامرة",
            "action & adventure", "action et aventure", "action y aventura",
            "aksiyon & macera", "aksiyon ve macera", "حركة ومغامرة", "أكشن ومغامرة"
        )
        add(
            "مغامرة",
            "adventure", "aventure", "avventura", "aventura", "macera",
            "περιπέτεια", "مغامرة"
        )
        add(
            "أنيميشن",
            "animation", "animazione", "animación", "animacion", "animação", "animacao",
            "animerat", "animasyon", "animationen", "رسوم متحركة"
        )
        add(
            "كوميدي",
            "comedy", "comédie", "comedie", "commedia", "comedia", "comédia", "comedia",
            "komödie", "komodie", "komedi", "κωμωδία", "كوميديا"
        )
        add(
            "جريمة",
            "crime", "crimen", "crimine", "krimi", "kriminal", "krim", "policier",
            "αστυνομική", "suç", "suc", "جريمة"
        )
        add(
            "وثائقي",
            "documentary", "documentaire", "documental", "documentário", "documentario",
            "dokumentarfilm", "belgesel", "ντοκυμαντέρ", "وثائقي"
        )
        add(
            "دراما",
            "drama", "drame", "dramma", "dram", "δράμα", "soap", "soap opera", "دراما"
        )
        add(
            "عائلي",
            "family", "famille", "familial", "famiglia", "família", "familia", "aile",
            "οικογένεια", "عائلي"
        )
        add(
            "خيال علمي وفانتازيا",
            "sci-fi & fantasy", "science-fiction & fantastique", "bilim kurgu & fantazi",
            "sci fi & fantasy", "επ. φαντασία - φαντασίας", "خيال علمي وفانتازيا"
        )
        add(
            "خيال علمي",
            "sci-fi", "sci fi", "science fiction", "science-fiction", "bilim kurgu",
            "ciencia ficción", "fantascienza", "خيال علمي"
        )
        add(
            "فانتازيا",
            "fantasy", "fantastique", "fantastico", "fantasía", "fantasia", "fantazi",
            "fantezi", "φαντασίας", "فانتازيا"
        )
        add(
            "غموض",
            "mystery", "mystère", "mistero", "misterio", "mystik", "mystikthriller",
            "gizem", "μυστηρίου", "غموض"
        )
        add(
            "رعب",
            "horror", "horreur", "orrore", "terror", "korku", "τρόμου", "رعب"
        )
        add(
            "رومانسي",
            "romance", "romantik", "romántico", "romantico", "ρωμαντική", "رومانسي"
        )
        add(
            "إثارة",
            "thriller", "θρίλερ", "gerilim", "suspense", "إثارة", "اثارة"
        )
        add(
            "حرب وسياسة",
            "war & politics", "guerre & politique", "guerra & politica",
            "savaş & politik", "savas & politik", "πόλεμος & πολιτική", "حرب وسياسة"
        )
        add(
            "حرب",
            "war", "guerre", "guerra", "savaş", "savas", "πόλεμος", "حرب"
        )
        add(
            "غربي",
            "western", "westeren", "far west", "غربي"
        )
        add(
            "أطفال",
            "kids", "kinder", "enfants", "bambini", "çocuklar", "cocuklar",
            "παιδικά", "أطفال"
        )
        add(
            "واقع",
            "reality", "reality-tv", "reality tv", "téléréalité", "telerealite",
            "realität", "realitat", "realtà", "realtà", "realidad", "gerçeklik",
            "gerceklik", "واقع"
        )
        add(
            "توك شو",
            "talk", "talk show", "talk-show", "talkshow", "télé-trottoir", "توك شو"
        )
        add(
            "تاريخي",
            "history", "histoire", "historia", "historisch", "tarih", "تاريخي"
        )
        add(
            "موسيقى",
            "music", "musique", "música", "musica", "musik", "müzik", "muzik",
            "μουσική", "موسيقى"
        )
        add(
            "رياضة",
            "sport", "sports", "spor", "esporte", "esport", "αθλητικά", "رياضة"
        )
        add(
            "سيرة",
            "biography", "biographie", "biografía", "biografia", "biyografi", "سيرة"
        )
        add("موسيقى", "musical", "musique", "música", "musica", "musik", "μουσική", "استعراضي")
        add("نوار", "film-noir", "film noir", "نوار")
        add("فيلم تلفزيوني", "tv movie", "téléfilm", "telefilm", "فيلم تلفزيوني")
        add("أنيمي", "anime", "أنيمي")
        add("قصير", "short", "court métrage", "cortometraje", "قصير")
        add("أخبار", "news", "nachrichten", "noticias", "أخبار")
        add("مسابقات", "game show", "quiz show", "مسابقات")
        add("للكبار", "adult", "erotic", "للكبار")
    }

    fun norm(raw: String): String {
        var s = raw.replace("&amp;", "&").lowercase()
        s = s.replace('\u0640', ' ')
        s = diacritics.replace(s, "")
        s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ى', 'ي').replace('ة', 'ه')
        s = junk.replace(s, " ")
        return spaces.replace(s, " ").trim()
    }

    fun label(raw: String): String? = labels[norm(raw)]
}
