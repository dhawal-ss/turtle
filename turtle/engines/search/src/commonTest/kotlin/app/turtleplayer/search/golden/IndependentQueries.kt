package app.turtleplayer.search.golden

/**
 * Queries the engine was never tuned on, over the same [GoldenCatalog]: written on 26 Dec 2026 before
 * the engine was run on any of them. Don't tune to a single row here: when one fails, fix the
 * general cause or leave it failing. New ideas for tuning belong in [GoldenQueries].
 */
object IndependentQueries {
    private fun t(q: String, id: String, c: Category) = GoldenQuery(q, Expect.Track(id), c)
    private fun a(q: String, name: String, c: Category) = GoldenQuery(q, Expect.Artist(name), c)

    val all: List<GoldenQuery> = listOf(
        t("mr brightside", "killers-brightside", Category.EXACT),
        t("anti hero", "taylor-antihero", Category.EXACT),
        t("bad guy", "billie-bad-guy", Category.EXACT),
        t("HEROES", "bowie-heroes", Category.EXACT),
        t("22", "taylor-22", Category.EXACT),
        t("505", "arctic-505", Category.EXACT),
        t("take on me", "aha-take", Category.EXACT),
        t("hey ya", "outkast-hey-ya", Category.EXACT),
        t("r u mine", "arctic-r-u-mine", Category.EXACT),
        t("not like us", "kendrick-not-like", Category.EXACT),
        a("the beatles", "The Beatles", Category.EXACT),
        a("guns n' roses", "Guns N' Roses", Category.EXACT),
        a("simon and garfunkel", "Simon & Garfunkel", Category.EXACT),
        a("tame impala", "Tame Impala", Category.EXACT),

        t("runing up that hill", "katebush-running", Category.TYPO),
        t("smooth space song beach hosue", "beach-house-space", Category.TYPO),
        t("marigld", "aimyon-marigold", Category.TYPO),
        t("mr brighstide", "killers-brightside", Category.TYPO),
        t("dispacito", "fonsi-despacito", Category.TYPO),
        t("feel good icn", "gorillaz-feel", Category.TYPO),
        a("fleetwood mc", "Fleetwood Mac", Category.TYPO),
        a("sabrina carpentar", "Sabrina Carpenter", Category.TYPO),
        a("led zepplin", "Led Zeppelin", Category.TYPO),
        a("micheal jackson", "Michael Jackson", Category.TYPO),

        t("running up th", "katebush-running", Category.PARTIAL),
        t("sweet chi", "gnr-sweet", Category.PARTIAL),
        t("take me to ch", "hozier-church", Category.PARTIAL),
        t("somebody who loves me", "whitney-dance", Category.PARTIAL),
        t("despac", "fonsi-despacito", Category.PARTIAL),
        t("heat wa", "glass-animals-heat", Category.PARTIAL),

        t("dreams the cranberries", "cranberries-dreams", Category.SONG_BY_ARTIST),
        t("hello lionel richie", "lionel-hello", Category.SONG_BY_ARTIST),
        t("stay by rihanna", "rihanna-stay", Category.SONG_BY_ARTIST),
        t("under pressure david bowie", "queen-under-pressure", Category.SONG_BY_ARTIST),
        t("get lucky pharrell", "daftpunk-get-lucky", Category.SONG_BY_ARTIST),
        t("crazy in love jay z", "beyonce-crazy", Category.SONG_BY_ARTIST),
        t("ryan adams wonderwall", "wonderwall-cover", Category.SONG_BY_ARTIST),
        t("prince purple rain", "prince-purple", Category.SONG_BY_ARTIST),
        t("dont stop believin journey", "journey-dont-stop", Category.SONG_BY_ARTIST),
        t("bts dynamite", "bts-dynamite", Category.SONG_BY_ARTIST),

        t("bjork army of me", "bjork-army", Category.ACCENTS),
        t("mylene farmer desenchantee", "mylene-desenchantee", Category.ACCENTS),
        t("despecha", "rosalia-despecha", Category.ACCENTS),
        t("dakiti", "bad-bunny-dakiti", Category.ACCENTS),
        a("sigur rós", "Sigur Rós", Category.ACCENTS),

        t("искала", "zemfira-iskala", Category.SCRIPTS),
        t("хочу перемен", "kino-peremen", Category.SCRIPTS),
        t("アイドル", "yoasobi-idol", Category.SCRIPTS),
        t("yoru ni kakeru", "yoasobi-yoru", Category.SCRIPTS),
        t("kenshi yonezu lemon", "kenshi-lemon", Category.SCRIPTS),

        t("blinding lights chromatics", "blinding-remix", Category.VERSION),
        t("creep acoustic radiohead", "creep-acoustic", Category.VERSION),
        t("bohemian rhapsody karaoke", "bohemian-karaoke", Category.VERSION),
        t("heroes live david bowie", "bowie-heroes-live", Category.VERSION),

        t("tractor sleeps beside the creek", "marrow-copper", Category.LYRICS),
        t("weightless for a while", "atlas-orbit", Category.LYRICS),
        t("tell me that the frequncy is mine", "owls-static", Category.LYRICS),

        GoldenQuery("abbey road", Expect.Album("Abbey Road", "The Beatles"), Category.ALBUM),
        GoldenQuery("nevermind nirvana", Expect.Album("Nevermind", "Nirvana"), Category.ALBUM),
        GoldenQuery("ok computer", Expect.Album("OK Computer", "Radiohead"), Category.ALBUM),
        GoldenQuery("future nostalgia dua lipa", Expect.Album("Future Nostalgia", "Dua Lipa"), Category.ALBUM),

        GoldenQuery("music for studying", Expect.Mix, Category.MOOD),
        GoldenQuery("sunday morning jazz", Expect.Mix, Category.MOOD),
        GoldenQuery("party", Expect.Mix, Category.MOOD),
        t("kendrick lamar 2017", "kendrick-humble", Category.YEAR),
    )

    /**
     * More of the same on two weak spots, other languages and versions of a song, written on 27 Dec 2026
     * before the engine was run on any of them. Kept apart so [all] can be compared with earlier rounds.
     */
    val languagesAndVersions: List<GoldenQuery> = listOf(
        t("звезда по имени солнце", "kino-zvezda", Category.SCRIPTS),
        t("звезда по имени", "kino-zvezda", Category.SCRIPTS),
        t("кино группа крови", "kino-gruppa", Category.SCRIPTS),
        t("група крови", "kino-gruppa", Category.SCRIPTS),
        t("земфира искала", "zemfira-iskala", Category.SCRIPTS),
        t("zemfira iskala", "zemfira-iskala", Category.SCRIPTS),
        a("монеточка", "Монеточка", Category.SCRIPTS),
        t("monetochka kazhdyy raz", "monetochka-raz", Category.SCRIPTS),
        t("hochu peremen", "kino-peremen", Category.SCRIPTS),
        t("うっせぇわ", "ado-usseewa", Category.SCRIPTS),
        t("マリーゴールド", "aimyon-marigold", Category.SCRIPTS),
        t("あいみょん マリーゴールド", "aimyon-marigold", Category.SCRIPTS),
        t("前前前世", "radwimps-zenzenzense", Category.SCRIPTS),
        t("zenzenzense", "radwimps-zenzenzense", Category.SCRIPTS),
        t("米津玄師 lemon", "kenshi-lemon", Category.SCRIPTS),
        a("米津玄師", "米津玄師", Category.SCRIPTS),
        t("yoasobi idol", "yoasobi-idol", Category.SCRIPTS),
        t("森高千里 雨", "moritaka-ame", Category.SCRIPTS),
        t("lạc trôi", "son-tung-lac-troi", Category.ACCENTS),
        t("son tung lac troi", "son-tung-lac-troi", Category.ACCENTS),
        t("la vie en rose", "piaf-vie", Category.ACCENTS),
        t("papaoutai stromae", "stromae-papaoutai", Category.ACCENTS),
        a("björk", "Björk", Category.ACCENTS),
        t("tití me preguntó", "bad-bunny-titi", Category.ACCENTS),

        t("hotel california live 1994", "eagles-hotel-live", Category.VERSION),
        t("yellow live at glastonbury", "coldplay-yellow-live", Category.VERSION),
        t("yellow cover", "yellow-cover", Category.VERSION),
        t("espresso slowed", "espresso-slowed", Category.VERSION),
        t("sabrina carpenter espresso sped up", "espresso-sped", Category.VERSION),
        t("smells like teen spirit karaoke instrumental", "teen-spirit-instr", Category.VERSION),
        t("david bowie heroes live", "bowie-heroes-live", Category.VERSION),
        t("radiohead creep", "radiohead-creep", Category.VERSION),
        t("the weeknd blinding lights", "weeknd-blinding", Category.VERSION),
        t("blinding lights chromatics remix", "blinding-remix", Category.VERSION),
        t("live forever oasis", "oasis-live-forever", Category.VERSION),
        t("boyce avenue yellow", "yellow-cover", Category.VERSION),
    )
}
