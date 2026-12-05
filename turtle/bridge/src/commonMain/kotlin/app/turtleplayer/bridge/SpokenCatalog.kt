package app.turtleplayer.bridge

/**
 * Podcast categories as Home's Podcasts filter offers them. Each leads with its best-known shows
 * ([shows], looked up by name) and fills up with what a search for [query] finds. Names and queries
 * are search terms, not UI text; a show YouTube Music does not carry is simply left out.
 */
enum class PodcastCategory(internal val query: String, internal val shows: List<String>) {
    COMEDY(
        "comedy podcast",
        listOf(
            "The Joe Rogan Experience", "This Past Weekend", "SmartLess", "Conan O'Brien Needs A Friend", "Kill Tony", "Bad Friends",
            "2 Bears, 1 Cave", "Flagrant", "Distractible", "The Basement Yard", "Good Hang with Amy Poehler", "Your Mom's House",
        ),
    ),
    TRUE_CRIME(
        "true crime podcast",
        listOf(
            "Crime Junkie", "Rotten Mango", "My Favorite Murder", "Morbid", "True Crime with Kendall Rae", "48 Hours", "Serial", "Casefile",
            "Last Podcast On The Left", "Small Town Murder", "MrBallen Podcast", "Crime Weekly",
        ),
    ),
    NEWS(
        "news podcast",
        listOf(
            "The Daily", "Up First", "Global News Podcast", "Today, Explained", "PBS NewsHour", "The Journal", "Pod Save America",
            "The Ben Shapiro Show", "Breaking Points", "The Megyn Kelly Show", "The Ezra Klein Show", "The Rest Is Politics",
        ),
    ),
    SOCIETY(
        "society and culture podcast",
        listOf(
            "Call Her Daddy", "Armchair Expert", "This American Life", "Stuff You Should Know", "The Mel Robbins Podcast",
            "On Purpose with Jay Shetty", "Modern Wisdom", "Club Shay Shay", "IMPAULSIVE", "Giggly Squad", "Therapuss", "Where Should We Begin",
        ),
    ),
    BUSINESS(
        "business podcast",
        listOf(
            "The Diary Of A CEO", "All-In", "My First Million", "Acquired", "How I Built This", "Planet Money", "The Ramsey Show",
            "Freakonomics Radio", "Founders", "Masters of Scale", "Invest Like the Best", "The Prof G Pod",
        ),
    ),
    TECHNOLOGY(
        "technology podcast",
        listOf(
            "Lex Fridman Podcast", "Darknet Diaries", "Hard Fork", "Waveform: The MKBHD Podcast", "The Vergecast", "Dwarkesh Podcast",
            "The WAN Show", "The a16z Show", "This Week in Tech", "Lightcone Podcast", "Latent Space", "Decoder",
        ),
    ),
    SPORTS(
        "sports podcast",
        listOf(
            "New Heights", "Pardon My Take", "The Pat McAfee Show", "The Bill Simmons Podcast", "Nightcap", "All The Smoke",
            "The Dan Le Batard Show", "Bussin' With The Boys", "Stick to Football", "The Draymond Green Show", "The Herd", "First Take",
        ),
    ),
    HEALTH(
        "health and wellness podcast",
        listOf(
            "Huberman Lab", "The Peter Attia Drive", "ZOE Science & Nutrition", "Feel Better, Live More", "The Dr. Hyman Show",
            "10% Happier", "The Model Health Show", "Mind Pump", "The Rich Roll Podcast", "The Proof", "Maintenance Phase", "We Can Do Hard Things",
        ),
    ),
    SCIENCE(
        "science podcast",
        listOf(
            "StarTalk", "Radiolab", "Science Vs", "The Skeptics' Guide to the Universe", "Hidden Brain", "Mindscape", "The Infinite Monkey Cage",
            "Why This Universe", "Unexplainable", "Big Think", "Into the Impossible", "SciFri Daily",
        ),
    ),
    HISTORY(
        "history podcast",
        listOf(
            "The Rest Is History", "Hardcore History", "History That Doesn't Suck", "Revolutions", "Fall of Civilizations",
            "The History of Rome", "Behind the Bastards", "You're Wrong About", "Empire", "American History Tellers", "Our Fake History", "Lore",
        ),
    ),
    EDUCATION(
        "educational podcast",
        listOf(
            "How to Be a Better Human", "Stuff You Should Know", "Philosophize This!", "The Tim Ferriss Show", "99% Invisible",
            "No Such Thing As A Fish", "TED Radio Hour", "The Knowledge Project", "Making Sense with Sam Harris", "Freakonomics Radio",
            "Everything Everywhere Daily", "The Art of Manliness",
        ),
    ),
    FILM_TV(
        "film and tv podcast",
        listOf(
            "The Rewatchables", "Office Ladies", "The Big Picture", "Las Culturistas", "WTF with Marc Maron", "Fresh Air", "H3 Podcast",
            "Ear Biscuits", "Scriptnotes", "Pod Meets World", "The Watch", "Literally! With Rob Lowe",
        ),
    ),
    MUSIC(
        "music podcast",
        listOf(
            "Tetragrammaton", "R&B Money", "The Joe Budden Podcast", "Drink Champs", "Broken Record", "Million Dollaz Worth Of Game",
            "Questlove Supreme", "Rap Radar", "Dissect", "And The Writer Is", "Popcast", "The Bootleg Kev Podcast",
        ),
    ),
    FICTION(
        "fiction storytelling podcast",
        listOf(
            "The Magnus Protocol", "The Magnus Archives", "Critical Role", "The NoSleep Podcast", "Old Gods of Appalachia",
            "Dungeons and Daddies", "The Adventure Zone", "CreepCast", "The Moth", "Snap Judgment", "Limetown", "Darkest Night",
        ),
    ),
    KIDS(
        "kids and family podcast",
        listOf(
            "Wow in the World", "Brains On!", "Story Pirates", "Koala Moon", "But Why", "Greeking Out", "Stories Podcast",
            "Smash Boom Best", "Story Time", "The Past and The Curious", "Who Smarted?", "Rebel Girls",
        ),
    ),
    SPIRITUALITY(
        "religion and spirituality podcast",
        listOf(
            "The Bible in a Year", "BibleProject", "The Bible Recap", "Elevation with Steven Furtick", "Joel Osteen Podcast", "Tara Brach",
            "The Oprah Podcast", "Girls Gone Bible", "The Catechism in a Year", "Mufti Menk", "On Being", "Secular Buddhism",
        ),
    ),
}

/** A book the audiobook shelves lead with: its [title] and [author], both used as search terms. */
class BookSeed(val title: String, val author: String)

/**
 * The shows and books Turtle's spoken-word shelves lead with, so the names a listener expects are
 * there before anything a search happens to rank first. Editorial lists: review them now and then.
 */
object SpokenCatalog {
    /** The best-known shows across every category. */
    val popularShows: List<String> = listOf(
        "The Joe Rogan Experience", "Call Her Daddy", "The Daily", "Crime Junkie", "Huberman Lab", "SmartLess", "The Diary Of A CEO",
        "Lex Fridman Podcast", "Stuff You Should Know", "This Past Weekend", "Armchair Expert", "Modern Wisdom", "Rotten Mango",
        "My Favorite Murder", "New Heights", "Pardon My Take", "The Mel Robbins Podcast", "Club Shay Shay", "On Purpose with Jay Shetty",
        "TED Radio Hour", "Hidden Brain", "Conan O'Brien Needs A Friend", "Morbid", "Kill Tony", "All-In", "The Bill Simmons Podcast",
        "The Rest Is History", "StarTalk", "IMPAULSIVE", "Distractible", "Bad Friends", "This American Life",
    )

    /**
     * Well-known books per category. Public-domain works only (published before 1929, or older), so a
     * full reading on YouTube is one anyone may upload, LibriVox's included.
     */
    internal val books: Map<AudiobookCategory, List<BookSeed>> = mapOf(
        AudiobookCategory.POPULAR to seeds(
            "Pride and Prejudice" to "Jane Austen", "The Great Gatsby" to "F. Scott Fitzgerald", "The Adventures of Sherlock Holmes" to "Arthur Conan Doyle",
            "Dracula" to "Bram Stoker", "Frankenstein" to "Mary Shelley", "Meditations" to "Marcus Aurelius", "The Art of War" to "Sun Tzu",
            "Think and Grow Rich" to "Napoleon Hill", "Alice's Adventures in Wonderland" to "Lewis Carroll", "The Count of Monte Cristo" to "Alexandre Dumas",
            "Crime and Punishment" to "Fyodor Dostoevsky", "The Picture of Dorian Gray" to "Oscar Wilde",
        ),
        AudiobookCategory.CLASSICS to seeds(
            "Jane Eyre" to "Charlotte Bronte", "Wuthering Heights" to "Emily Bronte", "Great Expectations" to "Charles Dickens", "A Tale of Two Cities" to "Charles Dickens",
            "Moby Dick" to "Herman Melville", "Anna Karenina" to "Leo Tolstoy", "War and Peace" to "Leo Tolstoy", "Les Miserables" to "Victor Hugo",
            "Little Women" to "Louisa May Alcott", "Don Quixote" to "Miguel de Cervantes", "The Odyssey" to "Homer", "The Brothers Karamazov" to "Fyodor Dostoevsky",
        ),
        AudiobookCategory.FICTION to seeds(
            "Adventures of Huckleberry Finn" to "Mark Twain", "The Call of the Wild" to "Jack London", "Heart of Darkness" to "Joseph Conrad",
            "The Metamorphosis" to "Franz Kafka", "Siddhartha" to "Hermann Hesse", "The Scarlet Letter" to "Nathaniel Hawthorne", "Robinson Crusoe" to "Daniel Defoe",
            "Gulliver's Travels" to "Jonathan Swift", "Madame Bovary" to "Gustave Flaubert", "The Age of Innocence" to "Edith Wharton",
        ),
        AudiobookCategory.MYSTERY to seeds(
            "The Hound of the Baskervilles" to "Arthur Conan Doyle", "A Study in Scarlet" to "Arthur Conan Doyle", "The Mysterious Affair at Styles" to "Agatha Christie",
            "The Secret Adversary" to "Agatha Christie", "The Moonstone" to "Wilkie Collins", "The Woman in White" to "Wilkie Collins",
            "The Thirty-Nine Steps" to "John Buchan", "The Murders in the Rue Morgue" to "Edgar Allan Poe",
        ),
        AudiobookCategory.SCIFI to seeds(
            "The Time Machine" to "H. G. Wells", "The War of the Worlds" to "H. G. Wells", "The Invisible Man" to "H. G. Wells",
            "Twenty Thousand Leagues Under the Sea" to "Jules Verne", "Journey to the Center of the Earth" to "Jules Verne",
            "Around the World in Eighty Days" to "Jules Verne", "A Princess of Mars" to "Edgar Rice Burroughs", "The Lost World" to "Arthur Conan Doyle",
        ),
        AudiobookCategory.ROMANCE to seeds(
            "Emma" to "Jane Austen", "Sense and Sensibility" to "Jane Austen", "Persuasion" to "Jane Austen", "North and South" to "Elizabeth Gaskell",
            "A Room with a View" to "E. M. Forster", "Northanger Abbey" to "Jane Austen", "Mansfield Park" to "Jane Austen", "Far from the Madding Crowd" to "Thomas Hardy",
        ),
        AudiobookCategory.HORROR to seeds(
            "Dracula" to "Bram Stoker", "Frankenstein" to "Mary Shelley", "Strange Case of Dr Jekyll and Mr Hyde" to "Robert Louis Stevenson",
            "The Call of Cthulhu" to "H. P. Lovecraft", "The Turn of the Screw" to "Henry James", "Carmilla" to "Sheridan Le Fanu",
            "The Legend of Sleepy Hollow" to "Washington Irving", "The Phantom of the Opera" to "Gaston Leroux",
        ),
        AudiobookCategory.SELF_HELP to seeds(
            "As a Man Thinketh" to "James Allen", "The Science of Getting Rich" to "Wallace Wattles", "Self-Reliance" to "Ralph Waldo Emerson",
            "How to Live on 24 Hours a Day" to "Arnold Bennett", "The Master Key System" to "Charles Haanel", "Acres of Diamonds" to "Russell Conwell",
            "Think and Grow Rich" to "Napoleon Hill", "Meditations" to "Marcus Aurelius",
        ),
        AudiobookCategory.BUSINESS to seeds(
            "The Richest Man in Babylon" to "George Clason", "The Wealth of Nations" to "Adam Smith", "The Art of Money Getting" to "P. T. Barnum",
            "The Science of Getting Rich" to "Wallace Wattles", "Think and Grow Rich" to "Napoleon Hill", "The Theory of the Leisure Class" to "Thorstein Veblen",
        ),
        AudiobookCategory.PHILOSOPHY to seeds(
            "Meditations" to "Marcus Aurelius", "The Republic" to "Plato", "Beyond Good and Evil" to "Friedrich Nietzsche", "Thus Spoke Zarathustra" to "Friedrich Nietzsche",
            "Tao Te Ching" to "Lao Tzu", "The Prince" to "Niccolo Machiavelli", "Letters from a Stoic" to "Seneca", "The Enchiridion" to "Epictetus",
        ),
        AudiobookCategory.BIOGRAPHY to seeds(
            "The Autobiography of Benjamin Franklin" to "Benjamin Franklin", "Narrative of the Life of Frederick Douglass" to "Frederick Douglass",
            "Up from Slavery" to "Booker T. Washington", "The Story of My Life" to "Helen Keller", "Twelve Years a Slave" to "Solomon Northup",
            "Walden" to "Henry David Thoreau", "Confessions" to "Saint Augustine", "Personal Memoirs" to "Ulysses S. Grant",
        ),
        AudiobookCategory.HISTORY to seeds(
            "The History of the Peloponnesian War" to "Thucydides", "The Histories" to "Herodotus", "The Decline and Fall of the Roman Empire" to "Edward Gibbon",
            "The Federalist Papers" to "Alexander Hamilton", "Common Sense" to "Thomas Paine", "The Souls of Black Folk" to "W. E. B. Du Bois",
            "The Gallic Wars" to "Julius Caesar", "Parallel Lives" to "Plutarch",
        ),
        AudiobookCategory.KIDS to seeds(
            "The Wonderful Wizard of Oz" to "L. Frank Baum", "Peter Pan" to "J. M. Barrie", "The Jungle Book" to "Rudyard Kipling", "Treasure Island" to "Robert Louis Stevenson",
            "The Secret Garden" to "Frances Hodgson Burnett", "Anne of Green Gables" to "L. M. Montgomery", "Winnie-the-Pooh" to "A. A. Milne",
            "The Wind in the Willows" to "Kenneth Grahame", "The Adventures of Tom Sawyer" to "Mark Twain", "Grimm's Fairy Tales" to "Brothers Grimm",
        ),
    )

    private fun seeds(vararg pairs: Pair<String, String>): List<BookSeed> = pairs.map { BookSeed(it.first, it.second) }

    private val SHOW_FILLER = setOf("the", "podcast", "official", "a", "an", "full", "episodes")
    private val BOOK_FILLER = setOf("the", "a", "an", "of", "and", "in", "to", "from", "on")
    private val TITLE_TAIL = Regex("\\s+(with|w/|by|from|hosted by)\\s+|\\s[-–—|]\\s|[:|(\\[]", RegexOption.IGNORE_CASE)

    private fun words(text: String, filler: Set<String>): List<String> =
        text.lowercase().replace('’', '\'').replace("'", "").replace("&", " and ")
            .split(Regex("[^\\p{L}\\p{N}%]+")).filter { it.isNotBlank() && it !in filler }

    /**
     * True when a show YouTube Music calls [title] is the show [wanted]. Hosts and taglines after the
     * name are ignored ("Armchair Expert with Dax Shepard"), and a one-word name must match whole, so
     * "Serial" is not "Serial Killers" and "The Daily" is not "The Daily Show".
     */
    internal fun sameShow(wanted: String, title: String): Boolean {
        val a = words(wanted.split(TITLE_TAIL).first(), SHOW_FILLER)
        val b = words(title.split(TITLE_TAIL).first(), SHOW_FILLER)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val (small, large) = if (a.size <= b.size) a to b else b to a
        return small.size >= 2 && large.containsAll(small) && small.size * 2 >= large.size
    }

    /** True when an upload titled [title] is a reading of [seed]: every word of the book's title is in it. */
    internal fun isReadingOf(seed: BookSeed, title: String): Boolean {
        val have = words(title, BOOK_FILLER).toSet()
        val want = words(seed.title, BOOK_FILLER)
        return want.isNotEmpty() && have.containsAll(want)
    }

    /** True when the upload's [title] names the book's author by surname, which a real reading usually does. */
    internal fun namesAuthor(seed: BookSeed, title: String): Boolean =
        words(seed.author, emptySet()).lastOrNull()?.let { it in words(title, emptySet()) } ?: false

    /** How much of a book one upload holds. */
    internal enum class Extent { WHOLE, FIRST_PART, FRAGMENT }

    private const val COUNT = "(\\d{1,2}|[ivxl]+|one|two|three|four|five|six|seven|eight|nine|ten)"
    private val CHAPTER = Regex("\\b(chapters?|ch|episodes?|ep|sections?|lessons?)\\.?\\s*$COUNT\\b")
    private val PART = Regex("\\b(parts?|pt|volumes?|vol|books?)\\.?\\s*$COUNT\\b")
    private val HASHTAG = Regex("#\\p{L}")
    private val NUMBERED = Regex("""^\s*[(\[]\s*(\d{1,2})\s*[)\]]""")
    private val FIRST = setOf("1", "i", "one")

    /**
     * What an upload titled [title] holds, going by its name: a single chapter, a later part or a
     * hashtag-stuffed clip is a [Extent.FRAGMENT]; "Part 1" of a long book is a [Extent.FIRST_PART].
     */
    internal fun extent(title: String): Extent {
        val t = title.lowercase()
        if (HASHTAG.containsMatchIn(t) || CHAPTER.containsMatchIn(t)) return Extent.FRAGMENT
        // "(4) Les Miserables. Audiobook, full length" is the fourth upload of a set.
        val number = PART.find(t)?.groupValues?.get(2) ?: NUMBERED.find(t)?.groupValues?.get(1) ?: return Extent.WHOLE
        return if (number in FIRST) Extent.FIRST_PART else Extent.FRAGMENT
    }
}
