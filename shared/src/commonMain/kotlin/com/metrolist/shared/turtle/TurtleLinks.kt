package com.metrolist.shared.turtle

/**
 * Turtle's own web pages, for upstream screens that link out (first run's privacy link, HOOKS.md #80
 * and #81). It lives in `:shared` because those screens cannot see the bridge; `TurtleRelease`
 * reuses the value, so Settings and first run open the same page.
 */
object TurtleLinks {
    /** Turtle's home page. */
    const val HOME = "https://dhawal.org/turtle/"

    /** Turtle's privacy policy. The page is built from `turtle/site/privacy/`; `turtle/docs/privacy.md` is the same text. */
    const val PRIVACY_POLICY = "https://dhawal.org/turtle/privacy/"
}
