package com.example.tvhub

import android.annotation.SuppressLint
import android.app.Activity
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.net.http.SslError
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast

/**
 * Full-screen WebView host for Google TV / Android TV.
 *
 * - Opens START_URL after a short fade-in/fade-out logo splash.
 * - Cursor mode (default): a wand cursor you move with the arrow keys.
 *     Arrows move it (hold to speed up), OK clicks, pushing against the top or
 *     bottom edge scrolls the page, Channel Up/Down (or Page Up/Down) scroll a
 *     big step. Menu / Info / Yellow toggles between cursor mode and the plain
 *     highlight-ring navigation.
 * - Upgrades http:// pages on stardom-world.com to https://, the way desktop
 *   Chrome does automatically.
 * - Un-sticks fixed page headers so they scroll away with the page.
 * - Lays pages out at LAYOUT_WIDTH CSS pixels wide (desktop-style grid).
 * - Asks the site's Google translate widget for English and hides the widget.
 * - Keeps cookies, so a normal sign-in persists between launches.
 * - Back: exits fullscreen video, then goes back a page, then closes the app.
 * - Media keys control the first <video> on the page.
 */
class MainActivity : Activity() {

    private fun getSavedLanguage(): String {
        val prefs = getSharedPreferences("tvhub_prefs", MODE_PRIVATE)
        // Until the person picks one, follow the device language.
        return prefs.getString("user_lang", null)
            ?: (if (java.util.Locale.getDefault().language == "ja") "ja" else "en")
    }

    // Saves the language and points the site's translation at it. The caller reloads whatever it needs.
    private fun applyLanguage(lang: String) {
        saveLanguage(lang)
        val googtransVal = if (lang == "ja") "/ja/ja" else "/ja/en"
        CookieManager.getInstance().apply {
            setCookie("https://www.stardom-world.com", "googtrans=" + googtransVal + "; Path=/")
            setCookie("https://www.stardom-world.com", "googtrans=" + googtransVal + "; Domain=.stardom-world.com; Path=/")
            flush()
        }
    }

    private fun saveLanguage(lang: String) {
        val prefs = getSharedPreferences("tvhub_prefs", MODE_PRIVATE)
        prefs.edit().putString("user_lang", lang).apply()
        appJa = lang == "ja"
        if (::metrics.isInitialized) metrics.appLanguage = lang
    }

    companion object {
        // Page-process recovery (2.68.9): kept here so they survive the rebuild of the screen.
        private var rendererGoneAt = 0L
        private var rendererGoneCount = 0
        private var resumeUrl: String? = null
        private const val START_URL = "https://www.stardom-world.com/"
        private const val TRANSITION_MAX_MS = 5000L   // as before 2.70.0: the transition screen never stays longer
        private const val TRANSITION_MIN_MS = 400L    // once up, it stays at least this long
        private const val APP_COVER_MAX_MS = 6000L    // the plain cover over an app-drawn page never stays longer (2 s until 2.72.0: too short on a slow TV)
        private const val SHELL_ON = true             // app page shell (2.71.0); false = app pages load the site's My page again
        private const val SHELL_TRANSLATE = true      // the shell includes the site's own page translator, as the site's pages do
        private const val LOGIN_LOGO_FRACTION = 0.26f
        private const val LOGIN_URL =
            "https://www.stardom-world.com/login?redirect_to=https%3A%2F%2Fwww.stardom-world.com%2Flogin"

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        // Cursor size in dp, and where the click point (the star centre) sits
        // inside the cursor image, as a fraction of its width/height.
        private const val CURSOR_DP = 56f
        private const val HOT_X = 0.234f
        private const val HOT_Y = 0.234f

        // Mouse-wheel "notches" sent when scrolling.
        private const val SCROLL_NOTCH = 2f

        // Width the page believes the screen is, in CSS pixels. Wider = more videos
        // per row but smaller text.
        private const val LAYOUT_WIDTH = 1440

        // The player control bar exists twice (a native overlay in full screen, an in-page bar under the player).
        // Both are built from this one list, from barLabel() and from barAction() so they cannot drift apart.
        private val BAR_IDS = listOf("prev", "back", "play", "fwd", "next", "mute", "cc", "quality", "speed", "full")
        // Not offered in the bar under the picture: the app draws its own EN / 日本語 captions in full screen only.
        private val BAR_FULLSCREEN_ONLY = setOf("cc")
        // 2.131.0: the player's StarScope telescope (the logging panel, assets/indexpanel.js) is off on both bars;
        // logging moved to the phone companion app. Everything behind it is still in the app: true brings it back.
        private const val PLAYER_TELESCOPE = false
        private const val BAR_ACCENT = "#FFB347"
        private const val BAR_TEXT_ON_ACCENT = "#1A1A1A"
        private const val BAR_RADIUS_DP = 10

        private const val SPLASH_MIN_MS = 20000L
        private const val SPLASH_MAX_MS = 25000L
        // The splash never finishes sooner than this, so the progress bar always visibly travels.
        private const val SPLASH_MIN_FILL_MS = 2600L

            private val TV_RAW_CSS = """
        html, body, #page-contents-search, #page-contents-index, #main-contents, main, .wrapper, header, .box-header, .header, nav, .nav-inner, .global-nav, .content-list, .content-info-box, .modal-content, .bg-dark, .bg-light, .box-section, .box-sort, .box-search, section, .container, .container-fluid, .col-12, .row, .tile-inner, .l-wrap-md, .ttl-wrap, .slick-slider, .slick-list, .slick-track, .slick-slide {
            background: #0B1118 !important;
            background-color: #0B1118 !important;
            color: #ffffff !important;
            box-shadow: none !important;
            border: none !important;
        }
        .content-thumbnail-box-inner {
            background-color: transparent !important;
        }
        /* The top header lives in the left slide-out menu now. */
        header, .box-header, .nav-inner, .header, #header { display: none !important; }
        html.tv-home .content-list, html.tv-home .box-section, html.tv-home .main-visual, html.tv-home .slider-inner,
        html.tv-home .box-main-visual, html.tv-home .container.box-main, html.tv-home .news-wrap {
            display: none !important;
        }
        header, .box-header, nav, .nav-inner, header::after, .box-header::after, .nav-inner::after, hr, .border-bottom {
            border: none !important;
            border-bottom: none !important;
            box-shadow: none !important;
        }
        .content-status-box, .tag, .tag.premium, .content-status-box span, [class*="tag"], [class*="premium"], .news-wrap, section.news-wrap, .tile-inner.news-wrap, [class*="news-wrap"], nav.box-breadCrumb, .box-breadCrumb, .list-breadCrumb, [class*="breadCrumb"], [class*="breadcrumb" i], .topic-path, ol.breadcrumb, ul.breadcrumb, .wswg-wrap, .inner-sm p, p.txt-gr, .box-set-info p, .set-info-text, .list-btn, footer nav, footer .container, .footer-logo, .box-copyright, footer ul, #toTopBtn, .TopBtn, a.TopBtn {
            display: none !important;
            visibility: hidden !important;
            opacity: 0 !important;
        }
        /* Hide grey description text, purchase banners, and social buttons */
        .movieMessage, .inner-sm, .fav-wrap, .box-set-detail, .box-contents-info, .box-contents-head, .btn-share, .box-share, .social-btn, .box-favorite, .btn-favorite, [class*="favorite"], [class*="share"], a[href*="previous"] {
            display: none !important;
            visibility: hidden !important;
            height: 0 !important;
            min-height: 0 !important;
            margin: 0 !important;
            padding: 0 !important;
        }
        /* Hide ONLY the match title text directly below video player */
        h1.ttl-lg, .box-content > h1 {
            display: none !important;
        }
        /* Remove grey background and collapse empty margins on detail-wrap container */
        .detail-wrap, .box-contents-detail, .content-ttl-wrap {
            background: transparent !important;
            background-color: transparent !important;
            border: none !important;
            box-shadow: none !important;
            margin-top: 0px !important;
            margin-bottom: 0px !important;
            padding-top: 0px !important;
            padding-bottom: 0px !important;
        }
        /* Completely hide second/subsequent category carousel section (e.g. '2026') on content pages, keeping Row 1 intact */
        .box-related-content ~ .box-related-content {
            display: none !important;
            visibility: hidden !important;
            height: 0px !important;
            min-height: 0px !important;
            margin: 0px !important;
            padding: 0px !important;
        }
        /* Reduce top margin above set title text tag (.ttl-md, h2.ttl-md) */
        .ttl-md, h2.ttl-md, .ttl-sub, .box-ttl-sub, .sub-category-ttl, .sub-category-list, .box-contents-sub {
            display: block !important;
            visibility: visible !important;
            opacity: 1 !important;
            color: #ffffff !important;
            font-weight: bold !important;
            margin-top: 2px !important;
            margin-bottom: 4px !important;
            padding-top: 0px !important;
            padding-bottom: 0px !important;
            height: auto !important;
            min-height: unset !important;
        }
        footer, .box-footer {
            display: block !important;
            background: #0B1118 !important;
            background-color: #0B1118 !important;
            padding: 20px 0 40px 0 !important;
            margin: 0 !important;
            border: none !important;
            text-align: center !important;
        }

        .content-info-box, .js-tilefix {
            height: auto !important;
            min-height: 64px !important;
            overflow: visible !important;
        }
        .content-info-box .ttl-xs, .ttl-xs.ellipsis, h3.ttl-xs, .content-info-box h3, .content-info-box h3 a, .content-info-box font {
            white-space: normal !important;
            display: -webkit-box !important;
            -webkit-line-clamp: 3 !important;
            -webkit-box-orient: vertical !important;
            overflow: hidden !important;
            text-overflow: ellipsis !important;
            height: auto !important;
            min-height: 4.4em !important;
            max-height: 4.8em !important;
            line-height: 1.45em !important;
            font-size: 15px !important;
            color: #ffffff !important;
            margin-bottom: 6px !important;
            padding-bottom: 2px !important;
        }
        .content-list-item, .content-list > div, article {
            margin-bottom: 12px !important;
            padding-bottom: 2px !important;
        }
        #tv-header-flex-wrapper {
            display: flex !important;
            flex-direction: row !important;
            flex-wrap: nowrap !important;
            align-items: center !important;
            justify-content: flex-start !important;
            gap: 16px !important;
            margin: 0 24px 0 0 !important;
            height: 44px !important;
            flex: 0 1 auto !important;
            min-width: 0 !important;
        }
        form.form-inline, .box-search form, .box-search .input-group, .input-group.flex-nowrap {
            width: 260px !important;
            max-width: 260px !important;
            flex: 0 1 260px !important;
            min-width: 170px !important;
            height: 44px !important;
            margin: 0 !important;
            background: transparent !important;
            display: flex !important;
            align-items: center !important;
        }
        form.form-inline input.form-control, form.form-inline input[type="text"], input[name="q[keyword]"] {
            height: 44px !important;
            font-size: 15px !important;
            padding-left: 14px !important;
            background-color: #1a1a1a !important;
            color: #ffffff !important;
            border: 1px solid #2A323C !important;
            border-radius: 4px 0 0 4px !important;
            box-sizing: border-box !important;
        }
        form.form-inline input[type="submit"], .input-group input[type="submit"], form[action*="search"] input[type="submit"], .input-group-btn, .input-group-append {
            height: 44px !important;
            min-width: 48px !important;
            font-size: 16px !important;
            background-color: #222B36 !important;
            color: #ffffff !important;
            border: 1px solid #2A323C !important;
            border-left: none !important;
            border-radius: 0 4px 4px 0 !important;
            box-sizing: border-box !important;
        }
        .global-nav-list.global-nav {
            display: none !important;
        }
        .btn-wrap, .btn-wrap *, .box-header-btn, .box-header-btn *, [class*="user"], [class*="account"], .dropdown-toggle {
            white-space: nowrap !important;
            max-width: none !important;
            width: auto !important;
            overflow: visible !important;
            word-break: normal !important;
        }
        .tv-acct-menu { display: none !important; }
        /* Header controls share one 44px band, all centred on it. */
        #tv-header-flex-wrapper > * { align-self: center !important; margin-top: 0 !important; margin-bottom: 0 !important; top: 0 !important; transform: none !important; }
        #tv-header-flex-wrapper form, #tv-header-flex-wrapper .input-group, #tv-header-flex-wrapper .box-search {
            margin-top: 0 !important; margin-bottom: 0 !important; padding-top: 0 !important; padding-bottom: 0 !important;
            top: 0 !important; position: relative !important; transform: none !important;
        }
        #tv-header-flex-wrapper .input-group { align-items: stretch !important; }
        #tv-section-select { height: 44px !important; margin-top: 0 !important; margin-bottom: 0 !important; align-self: center !important; }
        .dropdown-wrapper { display: flex !important; align-items: center !important; height: 44px !important; margin: 0 !important; padding: 0 !important; }
        .box-dropdown-key { display: inline-flex !important; align-items: center !important; height: 44px !important; margin: 0 !important; padding: 0 8px !important; line-height: 1 !important; }
        #tv-lang-li {
            margin-left: auto !important;
            padding-left: 16px !important;
        }
        #tv-section-select {
            width: 260px !important;
            max-width: 260px !important;
            flex: 0 1 260px !important;
            min-width: 170px !important;
            height: 44px !important;
            background-color: #1a1a1a !important;
            background-image: url("data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='48' height='44' viewBox='0 0 48 44'><rect width='48' height='44' fill='%232a2a2a'/><rect width='1' height='44' fill='%23333333'/><path d='M17 18 L24 26 L31 18' fill='none' stroke='%23ffffff' stroke-width='3' stroke-linecap='round' stroke-linejoin='round'/></svg>") !important;
            background-repeat: no-repeat !important;
            background-position: right center !important;
            background-size: 48px 44px !important;
            -webkit-appearance: none !important;
            appearance: none !important;
            color: #ffffff !important;
            border: 1px solid #2A323C !important;
            border-radius: 4px !important;
            font-size: 15px !important;
            font-weight: 500 !important;
            padding: 0 56px 0 14px !important;
            margin: 0 16px 0 0 !important;
            outline: none !important;
            cursor: pointer !important;
            display: inline-block !important;
            box-sizing: border-box !important;
            vertical-align: middle !important;
        }
        /* Same gold focus ring as the other highlighted items (no red glow). */
        #tv-section-select:focus {
            outline: 4px solid #FFB347 !important;
            outline-offset: 3px !important;
            box-shadow: none !important;
        }
        #tv-section-select option {
            background-color: #111111 !important;
            color: #ffffff !important;
            padding: 10px !important;
        }
        #tv-lang-toggle-btn {
            height: 32px !important;
            background: rgba(0, 0, 0, 0.25) !important;
            background-color: rgba(0, 0, 0, 0.25) !important;
            border: 2px solid rgba(255, 255, 255, 0.35) !important;
            border-radius: 16px !important;
            box-shadow: none !important;
            outline: none !important;
            padding: 2px !important;
            margin-left: 8px !important;
            cursor: pointer !important;
            display: inline-flex !important;
            align-items: center !important;
            box-sizing: border-box !important;
            vertical-align: middle !important;
        }
        #tv-lang-toggle-btn .tv-lang-opt {
            display: inline-block !important;
            height: 24px !important;
            line-height: 24px !important;
            padding: 0 10px !important;
            border-radius: 12px !important;
            font-size: 12px !important;
            font-weight: 700 !important;
            color: #ffffff !important;
            background: transparent !important;
            white-space: nowrap !important;
        }
        #tv-lang-toggle-btn .tv-lang-opt.tv-lang-on {
            background: #FFB347 !important;
            color: #1a1a1a !important;
        }
        #tv-lang-toggle-btn:focus, #tv-lang-toggle-btn:hover {
            border-color: #FFB347 !important;
            box-shadow: 0 0 0 3px rgba(255, 179, 71, 0.55), 0 0 14px rgba(255, 179, 71, 0.6) !important;
            outline: none !important;
        }
        #tv-fav-header-btn {
            height: 44px !important;
            line-height: 44px !important;
            background: transparent !important;
            background-color: transparent !important;
            color: #FFB347 !important;
            border: none !important;
            box-shadow: none !important;
            outline: none !important;
            font-size: 16px !important;
            font-weight: 700 !important;
            padding: 0 10px !important;
            margin-left: 12px !important;
            cursor: pointer !important;
            display: inline-block !important;
            box-sizing: border-box !important;
            vertical-align: middle !important;
            text-decoration: none !important;
            white-space: nowrap !important;
            flex: 0 0 auto !important;
        }
        #tv-fav-header-btn:focus, #tv-fav-header-btn:hover {
            color: #ffffff !important;
            text-shadow: 0 0 8px rgba(255, 179, 71, 0.8) !important;
            background: transparent !important;
            background-color: transparent !important;
            border: none !important;
        }
            background-color: #222B36 !important;
            border-color: #FFB347 !important;
        }
        .box-sort {
            background: #0B1118 !important;
            background-color: #0B1118 !important;
            padding: 12px 0 !important;
            margin: 10px 0 15px 0 !important;
            text-align: center !important;
            display: block !important;
            border: none !important;
        }
        .box-sort * {
            background: transparent !important;
            background-color: transparent !important;
            border: none !important;
            outline: none !important;
            box-shadow: none !important;
            margin: 0 !important;
            padding: 0 !important;
        }
        .box-sort > a, .box-sort a.btn {
            font-size: 17px !important;
            font-weight: 500 !important;
            color: #bbbbbb !important;
            padding: 6px 14px !important;
            margin: 0 8px !important;
            display: inline-block !important;
            background: transparent !important;
            background-color: transparent !important;
            border: none !important;
            text-decoration: none !important;
            cursor: pointer !important;
        }
        .box-sort > a.active, .box-sort a.btn.active {
            color: #FFB347 !important;
            font-weight: 700 !important;
            border-bottom: 2px solid #FFB347 !important;
            background: transparent !important;
        }
        .box-sort a i, .box-sort a font, .box-sort a span {
            color: inherit !important;
            font-size: inherit !important;
            font-weight: inherit !important;
            display: inline !important;
        }
        /* Sort bar on listing pages: evenly spaced, centred, readable, with one clean arrow after each label. */
        .box-sort { display: flex !important; flex-wrap: wrap !important; justify-content: center !important; align-items: center !important; gap: 14px 30px !important; padding: 14px 0 18px 0 !important; }
        .box-sort a, .box-sort a.btn { position: relative !important; display: inline-flex !important; align-items: center !important; gap: 10px !important; font-size: 23px !important; line-height: 1.2 !important; padding: 10px 6px 12px 6px !important; margin: 0 !important; background-image: none !important; white-space: nowrap !important; }
        .box-sort a::before { content: none !important; display: none !important; }
        .box-sort a::after { content: "\25BE" !important; display: inline-block !important; position: static !important; width: auto !important; height: auto !important; margin: 0 !important; padding: 0 !important; background: none !important; border: none !important; font-size: 20px !important; line-height: 1 !important; color: inherit !important; transform: none !important; }
        .box-sort a i, .box-sort a svg, .box-sort a img, .box-sort a [class*="icon"], .box-sort a [class*="arrow"], .box-sort a [class^="fa"] { display: none !important; }
        /* Unified Sub-Page Video Card & Rounded Thumbnail Styling */
        .content-thumbnail, .content-thumbnail-box, .content-thumbnail-box-inner, .tile-inner {
            border-radius: 8px 8px 0 0 !important;
            overflow: hidden !important;
        }
        .content-thumbnail-box-inner {
            border-radius: 8px 8px 0 0 !important;
            background-size: cover !important;
            background-position: center !important;
        }
        .content-list-item article, .content-list-item .tile-inner {
            background: #1a1a1a !important;
            border-radius: 8px !important;
            overflow: hidden !important;
            box-sizing: border-box !important;
        }
        .content-info-box, .content-list-item h3 {
            padding: 6px 7px !important;
            color: #ffffff !important;
            font-size: 15px !important;
            font-weight: bold !important;
            display: -webkit-box !important;
            -webkit-line-clamp: 4 !important;
            -webkit-box-orient: vertical !important;
            overflow: hidden !important;
            text-overflow: ellipsis !important;
            line-height: 1.45em !important;
            min-height: 5.8em !important;
        }
        /* Focus ring goes on the WHOLE card (thumbnail + title box), identical to the
           home page cards. Anything focusable INSIDE a card gets no ring of its own
           (this also beats the generic orange/red *:focus ring from focusJs). */
        .content-list-item *:focus, article *:focus, .tile-inner *:focus, a.tv-thumbnail-link:focus {
            outline: none !important;
            box-shadow: none !important;
            transform: none !important;
            border: none !important;
        }
        .content-list-item article:focus-within, .content-list-item .tile-inner:focus-within:not(article *), .content-list-item article:focus, .tv-card:focus {
            outline: 3px solid #F4C242 !important;
            outline-offset: 2px !important;
            box-shadow: 0 0 16px rgba(244, 194, 66, 0.8) !important;
            transform: scale(1.03) !important;
            opacity: 1 !important;
            position: relative !important;
            z-index: 5 !important;
            transition: transform 0.15s ease-in-out, outline 0.15s ease-in-out !important;
        }
        .content-thumbnail-box, .tile-inner, .content-list-item article {
            transition: transform 0.2s ease-in-out, opacity 0.2s ease-in-out !important;
        }
        /* No hover look on video cards: on a TV the pointer is never meant to be there, and a pointer left resting
           over a card (or the site's own a:hover dimming) left one card darkened that wasn't in focus. Focus is shown
           by the gold ring only. (Same cause as the dimmed menu row fixed in 2.15.2.) */
        .content-list-item article:hover:not(:focus-within), .content-list-item a:hover, .content-list-item a:hover *,
        .content-list-item:hover, .content-list-item:hover img, #tv-alt-list a:hover, #tv-alt-list a:hover *,
        #tv-tt a:hover, #tv-tt a:hover * {
            opacity: 1 !important;
            filter: none !important;
            mix-blend-mode: normal !important;
        }
        .content-list-item article:hover:not(:focus-within) {
            transform: none !important;
        }
        /* Home hero banner: focus is shown by the outline only, never by dimming the image.
           (Covers site rules like a:hover/a:focus { opacity } and darkening overlays.) */
        #tv-hero-container, #tv-hero-container a, a.tv-hero-card,
        a.tv-hero-card:hover, a.tv-hero-card:focus, a.tv-hero-card:active,
        a.tv-hero-card:hover img, a.tv-hero-card:focus img, a.tv-hero-card:active img {
            opacity: 1 !important;
            filter: none !important;
            mix-blend-mode: normal !important;
            -webkit-tap-highlight-color: transparent !important;
        }
        /* Hero banner: 5% smaller (width and, with it, height), centred, rounded, and the focus
           ring wraps the rounded edge. */
        #tv-hero-container {
            width: 95% !important;
            margin: 0 auto 35px auto !important;
        }
        a.tv-hero-card {
            display: block !important;
            width: 100% !important;
            border-radius: 18px !important;
            overflow: hidden !important;
            outline: none !important;
            transition: box-shadow 0.15s ease-in-out !important;
        }
        a.tv-hero-card img {
            width: 100% !important;
            height: auto !important;
            border-radius: 18px !important;
        }
        a.tv-hero-card:focus {
            outline: none !important;
            box-shadow: 0 0 0 2px #000000, 0 0 0 5px #F4C242, 0 0 16px rgba(244, 194, 66, 0.8) !important;
        }
        #tv-hero-container::before, #tv-hero-container::after,
        a.tv-hero-card::before, a.tv-hero-card::after {
            content: none !important;
            display: none !important;
        }
        /* Wrap titles at word boundaries only (the site's Japanese-oriented CSS can break
           English words mid-word). A single over-long word still wraps instead of overflowing. */
        .content-info-box, .content-info-box *, .content-list-item h3, .content-list-item h3 *, .ttl-xs, .ttl-xs * {
            word-break: normal !important;
            overflow-wrap: break-word !important;
            word-wrap: break-word !important;
            hyphens: none !important;
            -webkit-hyphens: none !important;
        }
        /* Same page margins as the home page grid: 1440px max width, 24px side padding,
           and room around carousels so edge cards (and their focus ring) are never clipped. */
        .container, .container-fluid {
            width: 100% !important;
            max-width: 1440px !important;
            margin-left: auto !important;
            margin-right: auto !important;
            padding-left: 24px !important;
            padding-right: 24px !important;
            box-sizing: border-box !important;
        }
        .row {
            margin-left: 0 !important;
            margin-right: 0 !important;
        }
        .content-list, .content-list.js-list-slide {
            margin-left: 0 !important;
            margin-right: 0 !important;
        }
        .slick-list {
            padding: 12px 10px !important;
            margin: 0 -10px !important;
        }
    """.trimIndent()

    }

    private lateinit var root: FrameLayout
    private lateinit var webView: WebView
    // Usage metrics (PostHog); does nothing unless a PostHog key is set. See Metrics.kt and docs/USAGE_METRICS.md.
    private lateinit var metrics: Metrics
    private lateinit var cursorView: ImageView
    private lateinit var splashView: FrameLayout
    private lateinit var splashLogo: ImageView
    private lateinit var splashProgress: SplashProgressView
    private var splashFinishing = false

    private lateinit var transitionOverlay: FrameLayout
    private lateinit var transitionView: TransitionOverlayView
    private var transitionStrip: android.widget.LinearLayout? = null
    private var transitionShowing = false
    // Transition screen between pages (2.70.0): when it went up, how long its fade is, and a counter that goes up with
    // every new page so a "ready" report from the page before is ignored.
    private var transitionShownAt = 0L
    private var transitionFadeMs = 500L
    private var navSeq = 0
    // App-drawn pages (2.70.1): a plain cover in the page colour, held over the site's own page from the moment it would
    // first show until the app's page is drawn on top of it. Not the transition screen: no wand, no Up next strip.
    private var appCover: View? = null
    private var appCoverSeq = -1
    private val hideAppCoverRunnable = Runnable {
        val v = appCover ?: return@Runnable
        if (v.visibility != View.VISIBLE) return@Runnable
        v.animate().alpha(0f).setDuration(120L).withEndAction { v.visibility = View.GONE }.start()
    }
    private var lastNavigatedUrl: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val screenMaySleep = Runnable { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    private var density = 1f

    private var cursorMode = false
    // True while keyboard focus is inside the embedded video player iframe (set by playerNavJs)
    @Volatile private var playerFocused = false
    // How many of the player's own buttons the focus has stepped past (0 = on the frame itself, 1 = Play).
    // Left at Play is swallowed: going further back lands on hidden controls in the player's top corner.
    @Volatile private var playerCtrlPos = 0
    private var okPending = false
    private val hideControlsRunnable = Runnable { hidePlayerControls() }
    private var okLongFired = false
    private var cursorX = 0f
    private var cursorY = 0f

    private var splashStartedAt = 0L
    private var splashDone = false

    // First-run guide (shown once, only to people who are not signed in), then the login page.
    private var onboardingView: OnboardingView? = null
    private var onboardingShowing = false
    private var authLoggedOut: Boolean? = null
    private var awaitingLogin = false
    @Volatile private var indexPanelOpen = false   // the private Index panel is showing (set by the page)
    @Volatile private var sideMenuOpen = false   // the left slide-out menu is showing (set by the page)
    private var authPending = false
    private var loginStarting = false
    private var loginRevealing = false
    private val authTimeoutRunnable = Runnable {
        if (authPending) {
            // Could not tell either way in time: carry on to the main page (not the guide).
            authPending = false
            showSplashProgress()
            onPageReady()
        }
    }
    private var splashDismissScheduled = false

        private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    // Bright ring around whatever the remote has selected (used when cursor mode is off).
    private val focusJs = """
        (function(){
          if (document.getElementById('tv-focus-style')) return;
          var s = document.createElement('style');
          s.id = 'tv-focus-style';
          s.textContent = '*:focus{outline:3px solid #F4C242 !important;outline-offset:2px !important;}';
          (document.head || document.documentElement).appendChild(s);
        })();
    """.trimIndent()

    private val removeFocusJs = """
        (function(){
          var s = document.getElementById('tv-focus-style');
          if (s && s.parentNode) s.parentNode.removeChild(s);
        })();
    """.trimIndent()

    // Turns a fixed/sticky header at the top of the page into a normal one, so it
    // scrolls away with the rest of the page instead of covering the content.
    // Reports whether the page looks signed out (a login link in the header or a password box).
    // Polls because the header can appear late on slow devices; "signed in" must hold for a few checks.
    private val authJs = """
        (function() {
          try {
            if (!window.AndroidHost || !window.AndroidHost.reportAuth) return;
            if (window.__tvAuthTimer) return;   // already checking on this page
            var tries = 0, inStreak = 0;
            window.__tvAuthTimer = setInterval(function() {
              tries++;
              var why = '';
              var out = !!document.querySelector('input[type=password]');
              if (out) why = 'password field';
              var hdr = document.querySelector('header, .box-header, .nav-inner, .header');
              if (!out && hdr) {
                var lk = hdr.querySelector('a[href*="login"], a[href*="sign_in"], a[href*="signin"]');
                if (lk) { out = true; why = 'link ' + (lk.getAttribute('href') || '') + ' / ' + (lk.textContent || '').trim().slice(0, 20); }
                var els = hdr.querySelectorAll('a, button');
                for (var i = 0; i < els.length && !out; i++) {
                  var t = (els[i].textContent || '').trim();
                  if (t.length < 30 && /log\s*in|ログイン|new registration|新規登録|新規会員/i.test(t)) { out = true; why = 'text ' + t; }
                }
              }
              if (out) {
                clearInterval(window.__tvAuthTimer);
                window.AndroidHost.reportAuth(true, location.pathname);
              } else if (hdr) {
                inStreak++;
                if (inStreak >= 2) {
                  clearInterval(window.__tvAuthTimer);
                  window.AndroidHost.reportAuth(false, location.pathname);
                }
              }
              if (tries >= 12) clearInterval(window.__tvAuthTimer);
            }, 1000);
          } catch (e) {}
        })();
    """

    // The site's login page, restyled to match the guide (same colours, fonts and sizes): no header,
    // large fields, a clear gold focus highlight, Down/Up through email -> password -> Log in ->
    // Continue without logging in, Enter submits. The page's own login logic and error messages are
    // untouched, so failed attempts and retries behave as on the site.
    private fun loginPageJs(): String {
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        val screenH = resources.displayMetrics.heightPixels.toFloat()
        val cssPerPx = LAYOUT_WIDTH.toFloat() / screenW
        val unit = density * cssPerPx   // CSS pixels in one dp
        val d = resources.getDrawable(R.drawable.splash_logo, null)
        val ratio = if (d != null && d.intrinsicWidth > 0) d.intrinsicHeight.toFloat() / d.intrinsicWidth else 0.25f
        val top = (screenH * 0.04f + screenW * LOGIN_LOGO_FRACTION * ratio + 16f * density) * cssPerPx
        return "var U = " + unit + "; var TOP = " + top + "; var JA = " + isJa + ";" + LOGIN_PAGE_JS_BODY
    }

    private val LOGIN_PAGE_JS_BODY = """
        (function() {
          // Only the login page (address starts with /login) is touched. The form may be drawn a moment after
          // the page loads, so this tries again for about ten seconds.
          var attempts = 0;
          function isLogin() { return location.pathname.indexOf('/login') === 0; }
          function attempt() {
            attempts++;
            var done = !!document.getElementById('tv-login-style') && !!document.querySelector('.tv-continue');
            if (done) { debugNote(); return; }
            if (isLogin()) {
              run();
              debugNote();
            } else if (attempts === 1) {
              if (window.AndroidHost && window.AndroidHost.loginPageReady) window.AndroidHost.loginPageReady(false);
            }
            if (attempts < 20) setTimeout(attempt, 500);
          }
          function debugNote() { }
          function run() {
          try {
            var gold = '#F4C242';
            function f(n) { return (n * U).toFixed(1) + 'px'; }
            if (!document.getElementById('tv-login-style')) {
              var st = document.createElement('style');
              st.id = 'tv-login-style';
              st.textContent =
                'html,body{background-color:#0B1118 !important;background-image:radial-gradient(circle,rgba(244,194,66,0.13) ' + f(2) + ',transparent ' + f(2.5) + ') !important;background-size:' + f(16) + ' ' + f(16) + ' !important;color:#fff !important;font-family:Roboto,Arial,sans-serif !important;}' +
                'main,section,article,.container,.container-fluid,.wrapper,.content,.card,.panel,.box,.login,.login-box,.login-form,form{background:transparent !important;border:0 !important;box-shadow:none !important;}' +
                'body::before{content:"";position:fixed;left:' + f(40) + ';top:' + f(430) + ';width:' + f(150) + ';height:' + f(150) + ';background:url("data:image/svg+xml,%3Csvg xmlns=%27http://www.w3.org/2000/svg%27 viewBox=%270 0 150 150%27%3E%3Cpath d=%27M40 20 46 48 74 54 46 60 40 88 34 60 6 54 34 48Z%27 fill=%27white%27/%3E%3Cpath d=%27M110 84 114 100 130 104 114 108 110 124 106 108 90 104 106 100Z%27 fill=%27white%27/%3E%3Cpath d=%27M24 112 27 122 37 125 27 128 24 138 21 128 11 125 21 122Z%27 fill=%27white%27/%3E%3C/svg%3E") no-repeat;background-size:contain;pointer-events:none;}' +
                '.tv-lbl{text-transform:uppercase !important;letter-spacing:1px !important;font-weight:900 !important;}' +
                '.tv-lbl::after{content:" ・ " attr(data-jp);text-transform:none;}' +
                'header,.box-header,.nav-inner,.header,footer,.footer,.breadcrumb,.breadcrumbs,#header,#footer{display:none !important;}' +
                'body{padding-top:' + TOP.toFixed(1) + 'px !important;}' +
                'form{width:' + f(620) + ' !important;max-width:100% !important;margin:0 auto !important;}' +
                'label{color:' + gold + ' !important;font-size:' + f(16) + ' !important;font-weight:bold !important;}' +
                'input[type=text],input[type=email],input[type=password],input:not([type]){display:block !important;height:' + f(64) + ' !important;font-size:' + f(24) + ' !important;padding:0 ' + f(24) + ' !important;margin:' + f(12) + ' 0 0 0 !important;background:#111 !important;color:#fff !important;border:' + f(4) + ' solid #fff !important;border-radius:' + f(16) + ' !important;width:100% !important;box-sizing:border-box !important;box-shadow:none !important;outline:none !important;}' +
                'input[type=text]:focus,input[type=email]:focus,input[type=password]:focus,input:not([type]):focus{background:#2A2410 !important;border:' + f(6) + ' solid ' + gold + ' !important;box-shadow:none !important;outline:none !important;}' +
                'button[type=submit],input[type=submit],.tv-btn{display:block !important;width:' + f(620) + ' !important;max-width:100% !important;height:' + f(60) + ' !important;margin:' + f(14) + ' auto 0 auto !important;font-size:' + f(20) + ' !important;font-weight:bold !important;font-family:Roboto,Arial,sans-serif !important;background:transparent !important;color:#fff !important;border:' + f(4) + ' solid #fff !important;border-radius:' + f(60) + ' !important;box-shadow:none !important;outline:none !important;cursor:pointer;}' +
                'button[type=submit]:focus,input[type=submit]:focus,.tv-btn:focus{background:#FFB347 !important;color:#111 !important;border:' + f(4) + ' solid #fff !important;box-shadow:none !important;outline:none !important;}' +
                'a{color:' + gold + ' !important;font-size:' + f(18) + ' !important;}' +
                'a.tv-keep{display:inline-block !important;margin:' + f(12) + ' ' + f(14) + ' 0 ' + f(14) + ' !important;}' +
                'p,li,span,div{font-size:' + f(18) + ';}' +
                '.error,.errors,.alert,.alert-danger,.notice,.flash,[role=alert],[class*=error],[class*=Error],[class*=alert],[id*=error]{color:#FF7A66 !important;font-size:' + f(20) + ' !important;text-align:center !important;}' +
                '.tv-login-jp{color:' + gold + ';font-size:' + f(54) + ';font-weight:900;text-align:center;margin:0;line-height:1.05;}' +
                '.tv-login-title{color:#fff;font-size:' + f(26) + ';font-weight:900;text-align:center;margin:' + f(4) + ' 0 ' + f(8) + ' 0;}' +
                '.tv-login-hint{display:none !important;}';
              document.head.appendChild(st);
            }

            var HDR_SEL = 'header, nav, [role=banner], [class*=header], [id*=header], [class*=Header], [id*=Header], [class*=navbar], [id*=navbar], [class*=gnav], [id*=gnav], [class*=menu], [id*=menu]';
            // The site's top bar holds its own small login form, so the real one is the password field
            // outside the top bar (the last one on the page if that cannot be told).
            function pwInput() {
              var all = [].slice.call(document.querySelectorAll('input[type=password]'));
              var main = all.filter(function(e) { return !e.closest(HDR_SEL); });
              var l = main.length ? main : all;
              return l.length ? l[l.length - 1] : null;
            }
            function scope() { var pw = pwInput(); return (pw && pw.closest('form')) || document; }
            function visible(e) { var r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0 && !e.disabled; }
            function inputs() {
              return [].slice.call(scope().querySelectorAll('input')).filter(function(e) {
                var t = (e.type || 'text').toLowerCase();
                return ['hidden', 'checkbox', 'radio', 'submit', 'button', 'image'].indexOf(t) < 0 && visible(e);
              });
            }
            function submitBtn() {
              var sc = scope();
              var b = sc.querySelector('button[type=submit], input[type=submit]');
              if (b && visible(b)) return b;
              var all = [].slice.call(sc.querySelectorAll('button, input[type=button], a.btn'));
              for (var i = 0; i < all.length; i++) {
                if (all[i].classList.contains('tv-btn')) continue;
                var t = (all[i].textContent || all[i].value || '').trim();
                if (/log\s*in|ログイン|sign\s*in/i.test(t) && visible(all[i])) return all[i];
              }
              return null;
            }
            function contBtn() { return document.querySelector('.tv-continue'); }
            function order() {
              var list = inputs();
              var b = submitBtn();
              if (b) list.push(b);
              var c = contBtn();
              if (c) list.push(c);
              return list;
            }
            function doSubmit() {
              var b = submitBtn();
              if (b) { b.click(); return; }
              var pw = pwInput();
              var fm = pw && pw.closest('form');
              if (fm) { if (fm.requestSubmit) fm.requestSubmit(); else fm.submit(); }
            }

            // Bilingual field labels (display only: a CSS suffix on the site's own labels).
            try {
              var lbIns = inputs();
              for (var li = 0; li < lbIns.length; li++) {
                var inp = lbIns[li];
                var lb = (inp.id && document.querySelector('label[for="' + inp.id + '"]')) || inp.closest('label') ||
                  (inp.previousElementSibling && inp.previousElementSibling.tagName === 'LABEL' ? inp.previousElementSibling : null);
                if (lb && !lb.classList.contains('tv-lbl')) {
                  lb.classList.add('tv-lbl');
                  lb.setAttribute('data-jp', inp.type === 'password' ? 'パスワード' : 'メール');
                }
              }
            } catch (e1) {}

            // The site's two helper links under the form ("unable to log in", "Register here") stay: if any
            // hiding rule above caught a box around them, that box is shown again.
            try {
              var anchors = document.querySelectorAll('a');
              for (var ai = 0; ai < anchors.length; ai++) {
                var at = (anchors[ai].textContent || '').toLowerCase();
                if (/unable to log|register|ログイン(でき|できない)|新規|登録|アカウント/.test(at) && !anchors[ai].closest(HDR_SEL)) {
                  anchors[ai].classList.add('tv-keep');
                  for (var el = anchors[ai]; el && el !== document.body; el = el.parentElement) {
                    if (getComputedStyle(el).display === 'none') el.style.setProperty('display', el.tagName === 'A' ? 'inline' : 'block', 'important');
                  }
                }
              }
            } catch (e2) {}

            // Title, hint and the "continue without logging in" button, added around the site's form.
            var pw0 = pwInput();
            var f0 = pw0 && pw0.closest('form');
            if (f0 && f0.parentNode) {
              if (!document.querySelector('.tv-login-title')) {
                var ttl = document.createElement('div');
                ttl.className = 'tv-login-title';
                ttl.textContent = JA ? 'Stardom World にログイン' : 'Log in to Stardom World';
                var hint = document.createElement('div');
                hint.className = 'tv-login-hint';
                hint.textContent = JA ? 'Stardom World のアカウントでログインするか、ログインせずに続けられます。' : 'Use your Stardom World account, or carry on without one.';
                var jpt = document.createElement('div');
                jpt.className = 'tv-login-jp';
                jpt.setAttribute('translate', 'no');
                jpt.classList.add('notranslate');
                jpt.textContent = 'ログイン。';
                f0.parentNode.insertBefore(jpt, f0);
                f0.parentNode.insertBefore(ttl, f0);
                f0.parentNode.insertBefore(hint, f0);
              }
              if (!document.querySelector('.tv-continue')) {
                var cb = document.createElement('button');
                cb.type = 'button';
                cb.className = 'tv-btn tv-continue';
                cb.textContent = JA ? 'ログインせずに続ける' : 'Continue without logging in';
                cb.onclick = function() { if (window.AndroidHost && window.AndroidHost.browseWithoutLogin) window.AndroidHost.browseWithoutLogin(); };
                f0.parentNode.insertBefore(cb, f0.nextSibling);
              }
            }

            if (!window.__tvLoginKeys) {
              window.__tvLoginKeys = true;
              document.addEventListener('keydown', function(e) {
                if (!isLogin()) return;
                var list = order();
                var i = list.indexOf(document.activeElement);
                if (i < 0) return;
                if (e.keyCode === 40 || e.keyCode === 38) {
                  e.preventDefault();
                  e.stopPropagation();
                  var n = e.keyCode === 40 ? Math.min(i + 1, list.length - 1) : Math.max(i - 1, 0);
                  list[n].focus();
                } else if (e.keyCode === 13 && document.activeElement.tagName === 'INPUT') {
                  e.preventDefault();
                  e.stopPropagation();
                  var ins = inputs();
                  var k = ins.indexOf(document.activeElement);
                  if (k >= 0 && k < ins.length - 1) ins[k + 1].focus(); else doSubmit();
                }
              }, true);
            }

            // The site's own rules can out-rank a style sheet even with !important, so the look is also set
            // directly on each element (an inline !important wins), and re-applied while the page settles
            // and whenever the focus moves.
            function imp(el, props) {
              for (var k in props) { try { el.style.setProperty(k, props[k], 'important'); } catch (e3) {} }
            }
            function restyle() {
              if (!isLogin()) return;
              try {
                var fm = scope();
                var active = document.activeElement;
                imp(document.documentElement, { 'background-color': '#000', 'background-image': 'radial-gradient(circle,rgba(244,194,66,0.13) ' + f(2) + ',transparent ' + f(2.5) + ')', 'background-size': f(16) + ' ' + f(16) });
                imp(document.body, { 'background-color': 'transparent', 'background-image': 'none', 'color': '#fff', 'padding-top': f(14), 'margin': '0' });
                // boxes around the form: no cards, no frames
                if (fm && fm !== document) {
                  for (var an = fm; an && an !== document.body && an !== document.documentElement; an = an.parentElement) {
                    imp(an, { 'background': 'transparent', 'border': '0', 'box-shadow': 'none', 'filter': 'none', 'opacity': '1', 'padding-top': '0', 'margin-top': '0', 'min-height': '0' });
                  }
                  imp(fm, { 'width': f(620), 'max-width': '100%', 'margin': '0 auto' });
                }
                // the site's top bar (categories, search, log in, language) is not wanted here
                var hs = document.querySelectorAll('header, nav, [role=banner], [class*=header], [id*=header], [class*=Header], [id*=Header], [class*=navbar], [id*=navbar], [class*=gnav], [id*=gnav], [class*=menu], [id*=menu]');
                for (var hi = 0; hi < hs.length; hi++) {
                  var he = hs[hi];
                  if (he.contains(fm) || he.classList.contains('tv-keep') || he.querySelector('.tv-keep') || he.querySelector('.tv-login-title') || he.id === 'tv-login-dbg') continue;
                  if (/cookie|consent|privacy/i.test((he.id || '') + ' ' + (he.className && he.className.toString ? he.className.toString() : ''))) continue;
                  imp(he, { 'display': 'none' });
                }
                var ins = inputs();
                for (var ii = 0; ii < ins.length; ii++) {
                  var fo = ins[ii] === active;
                  imp(ins[ii], {
                    'display': 'block', 'height': f(52), 'font-size': f(22), 'padding': '0 ' + f(22), 'margin': f(6) + ' 0 0 0',
                    'background': fo ? '#2A2410' : '#111', 'color': '#fff', 'border': (fo ? f(6) : f(4)) + ' solid ' + (fo ? gold : '#fff'),
                    'border-radius': f(16), 'width': '100%', 'box-sizing': 'border-box', 'box-shadow': 'none', 'outline': 'none', 'text-shadow': 'none', 'filter': 'none', '-webkit-appearance': 'none'
                  });
                  var lb2 = (ins[ii].id && document.querySelector('label[for="' + ins[ii].id + '"]')) || ins[ii].closest('label') || (ins[ii].previousElementSibling && ins[ii].previousElementSibling.tagName === 'LABEL' ? ins[ii].previousElementSibling : null);
                  if (lb2) imp(lb2, { 'color': gold, 'font-size': f(14), 'font-weight': '900', 'text-shadow': 'none', 'margin': f(8) + ' 0 0 0', 'padding': '0', 'line-height': '1.2', 'display': 'block' });
                }
                var bs = [].slice.call(fm.querySelectorAll('button, input[type=submit]')).concat([].slice.call(document.querySelectorAll('.tv-continue')));
                for (var bi = 0; bi < bs.length; bi++) {
                  if (!visible(bs[bi])) continue;
                  var bf = bs[bi] === active;
                  imp(bs[bi], {
                    'display': 'block', 'width': f(620), 'max-width': '100%', 'height': f(48), 'margin': f(10) + ' auto 0 auto', 'padding': '0', 'font-size': f(18), 'font-weight': 'bold',
                    'background': bf ? '#FFB347' : 'transparent', 'color': bf ? '#111' : '#fff', 'border': f(4) + ' solid #fff', 'border-radius': f(60),
                    'box-shadow': 'none', 'outline': 'none', 'text-shadow': 'none', 'filter': 'none'
                  });
                }
                var jp = document.querySelector('.tv-login-jp');
                if (jp) imp(jp, { 'display': 'block', 'color': gold, 'font-size': f(44), 'font-weight': '900', 'text-align': 'center', 'margin': '0', 'line-height': '1.05' });
                var tt = document.querySelector('.tv-login-title');
                if (tt) imp(tt, { 'display': 'block', 'color': '#fff', 'font-size': f(22), 'font-weight': '900', 'text-align': 'center', 'margin': f(2) + ' 0 ' + f(2) + ' 0' });
                var kk = document.querySelectorAll('a.tv-keep');
                for (var ki = 0; ki < kk.length; ki++) imp(kk[ki], { 'color': gold, 'font-size': f(16), 'display': 'inline-block', 'margin': f(8) + ' ' + f(12) + ' 0 ' + f(12), 'text-shadow': 'none' });
              } catch (e4) { var d4 = document.getElementById('tv-login-dbg'); if (d4) d4.textContent = 'restyle error: ' + e4; }
            }
            restyle();
            if (!window.__tvLoginRestyle) {
              var rs = 0;
              window.__tvLoginRestyle = setInterval(function() { rs++; restyle(); if (rs > 40) clearInterval(window.__tvLoginRestyle); }, 700);
              document.addEventListener('focusin', restyle, true);
              document.addEventListener('focusout', function() { setTimeout(restyle, 0); }, true);
            }

            // Tell the app the page is ready, and put the focus on the first field.
            var tries = 0, reported = false;
            var timer = setInterval(function() {
              tries++;
              var ins = inputs();
              if (ins.length) {
                if (!reported) {
                  reported = true;
                  if (window.AndroidHost && window.AndroidHost.loginPageReady) window.AndroidHost.loginPageReady(true);
                }
                if (order().indexOf(document.activeElement) < 0 && !document.getElementById('tv-ck-card')) {
                  try { ins[0].focus({ preventScroll: true }); } catch (e) { ins[0].focus(); }
                  try { window.scrollTo(0, 0); } catch (e) {}
                }
                if (tries > 8) clearInterval(timer);
              } else if (tries > 30) {
                clearInterval(timer);
              }
            }, 300);
          } catch (e) { var dd = document.getElementById('tv-login-dbg'); if (dd) dd.textContent = 'login-js error: ' + e; }
          }
          attempt();
        })();
    """


    // The site's cookie banner is hard to reach with a remote. When one appears (found by its Allow /
    // Deny buttons), a large card is shown above it with the same two choices; pressing one presses the
    // site's own button, so the answer is the site's real answer. Nothing is shown if no banner appears.
    private fun cookieBannerJs(): String {
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        val cssPerPx = LAYOUT_WIDTH.toFloat() / screenW
        val unit = density * cssPerPx
        return "var U = " + unit + "; var JA = " + isJa + ";" + COOKIE_BANNER_JS_BODY
    }

    private val COOKIE_BANNER_JS_BODY = """
        (function() {
          if (window.__tvCookieWatch) return;
          window.__tvCookieWatch = true;
          var gold = '#F4C242';
          function f(n) { return (n * U).toFixed(1) + 'px'; }
          function vis(e) { if (!e || !e.getBoundingClientRect) return false; var r = e.getBoundingClientRect(); var cs = getComputedStyle(e); return r.width > 0 && r.height > 0 && cs.display !== 'none' && cs.visibility !== 'hidden'; }
          var ALLOW = /^(allow all|accept all|accept|allow|agree|i agree|ok|すべて許可|すべて同意|同意する|同意)$/i;
          var DENY = /^(deny|reject all|reject|decline|refuse|拒否|すべて拒否)$/i;
          function find(re) {
            var els = document.querySelectorAll('button, a, [role=button], input[type=button], input[type=submit]');
            for (var i = 0; i < els.length; i++) {
              var t = ((els[i].textContent || els[i].value || '') + '').replace(/\s+/g, ' ').trim();
              if (re.test(t) && vis(els[i]) && !els[i].closest('#tv-ck-card')) return els[i];
            }
            return null;
          }
          function holder(btn) {
            var d = document.getElementById('CybotCookiebotDialog');
            if (d && vis(d)) return d;
            for (var e = btn, n = 0; e && e !== document.body && n < 10; e = e.parentElement, n++) {
              var pos = getComputedStyle(e).position;
              if ((pos === 'fixed' || pos === 'sticky' || pos === 'absolute') && /cookie|クッキー/i.test(e.textContent || '')) return e;
            }
            return null;
          }
          // Once the banner has been answered, anything of its that is still stuck to the bottom edge
          // (an empty strip, a leftover bar) is put away.
          function tidy() {
            try {
              var all = document.querySelectorAll('[id*=ookie],[class*=ookie],[id*=onsent],[class*=onsent],[id*=Cybot],[class*=Cybot]');
              for (var i = 0; i < all.length; i++) {
                var e = all[i];
                if (e.id === 'tv-ck-card' || e.id === 'tv-ck-back') continue;
                var cs = getComputedStyle(e);
                if (cs.position !== 'fixed') continue;
                var r = e.getBoundingClientRect();
                if (r.height > 0 && r.bottom >= window.innerHeight - 3 && r.height < window.innerHeight * 0.4) e.style.setProperty('display', 'none', 'important');
              }
            } catch (e1) {}
          }
          var shown = false, tries = 0, prev = null;
          function close() {
            var c = document.getElementById('tv-ck-card'), b = document.getElementById('tv-ck-back');
            if (c) c.remove();
            if (b) b.remove();
            tidy();
            window.removeEventListener('keydown', onKey, true);
            try { if (prev && document.contains(prev)) prev.focus({ preventScroll: true }); } catch (e) {}
          }
          function btnStyle(b, on) {
            b.style.cssText = 'display:block;min-width:' + f(260) + ';height:' + f(56) + ';padding:0 ' + f(28) + ';font:900 ' + f(20) + ' Roboto,Arial,sans-serif;border-radius:' + f(60) + ';border:' + f(4) + ' solid #fff;outline:none;cursor:pointer;' +
              (on ? 'background:#FFB347;color:#111;box-shadow:none;' : 'background:transparent;color:#fff;box-shadow:none;');
          }
          var btns = [];
          function paint() { var a = document.activeElement; for (var i = 0; i < btns.length; i++) btnStyle(btns[i].el, btns[i].el === a); }
          function onKey(e) {
            var k = e.keyCode;
            if (k === 37 || k === 39) {
              e.preventDefault(); e.stopPropagation();
              var i = 0; for (var j = 0; j < btns.length; j++) if (btns[j].el === document.activeElement) i = j;
              var n = Math.max(0, Math.min(btns.length - 1, i + (k === 37 ? -1 : 1)));
              btns[n].el.focus(); paint();
            } else if (k === 38 || k === 40) {
              e.preventDefault(); e.stopPropagation();
            } else if (k === 13 || k === 23) {
              e.preventDefault(); e.stopPropagation();
              for (var q = 0; q < btns.length; q++) if (btns[q].el === document.activeElement) { btns[q].go(); break; }
            }
          }
          function show(allowBtn, denyBtn, box) {
            shown = true;
            prev = document.activeElement;
            var back = document.createElement('div');
            back.id = 'tv-ck-back';
            back.style.cssText = 'position:fixed;left:0;top:0;right:0;bottom:0;background:rgba(0,0,0,0.82);z-index:2147483646;';
            var card = document.createElement('div');
            card.id = 'tv-ck-card';
            card.style.cssText = 'position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);width:' + f(720) + ';max-width:92vw;box-sizing:border-box;padding:' + f(36) + ' ' + f(40) + ';background:#000;border:' + f(5) + ' solid #fff;border-radius:' + f(32) + ';text-align:center;z-index:2147483647;font-family:Roboto,Arial,sans-serif;-webkit-user-select:none;user-select:none;';
            var jp = document.createElement('div');
            jp.setAttribute('translate', 'no'); jp.className = 'notranslate';
            jp.style.cssText = 'color:' + gold + ';font-size:' + f(48) + ';font-weight:900;line-height:1.1;';
            jp.textContent = 'クッキー。';
            var en = document.createElement('div');
            en.style.cssText = 'color:#fff;font-size:' + f(24) + ';font-weight:900;margin-top:' + f(6) + ';';
            en.textContent = JA ? 'このサイトはクッキーを使います' : 'This site uses cookies';
            var row = document.createElement('div');
            row.style.cssText = 'display:flex;gap:' + f(20) + ';justify-content:center;margin-top:' + f(26) + ';padding:' + f(8) + ';';
            btns = [];
            function mk(label, target) {
              var b = document.createElement('button');
              b.type = 'button';
              b.textContent = label;
              b.addEventListener('click', function() { try { target.click(); } catch (e) {} setTimeout(finish, 2500); });
              row.appendChild(b);
              btns.push({ el: b, go: function() { b.click(); } });
            }
            if (denyBtn) mk(JA ? '拒否' : 'Deny', denyBtn);
            if (allowBtn) mk(JA ? 'すべて許可' : 'Allow all', allowBtn);
            card.appendChild(jp); card.appendChild(en); card.appendChild(row);
            document.body.appendChild(back);
            document.body.appendChild(card);
            window.addEventListener('keydown', onKey, true);
            btns[0].el.focus();
            paint();
            var watch = setInterval(function() {
              if (!document.getElementById('tv-ck-card')) { clearInterval(watch); return; }
              if (!document.contains(box) || !vis(box)) { clearInterval(watch); close(); }
            }, 400);
            function finish() { clearInterval(watch); close(); }
          }
          var timer = setInterval(function() {
            tries++;
            if (!shown) {
              var allowBtn = find(ALLOW), denyBtn = find(DENY);
              var anchor = denyBtn || allowBtn;
              var box = anchor ? holder(anchor) : null;
              if (box && (allowBtn || denyBtn)) show(allowBtn, denyBtn, box);
            }
            if (tries > 40 || shown) clearInterval(timer);
          }, 500);
        })();
    """

    private val headerJs = """
        (function(){
          if (window.__tvHeaderFix) return;
          window.__tvHeaderFix = true;
          // The page is laid out at a fixed width, so it should never scroll sideways: if focusing
          // something at the far right nudges it, put it straight back.
          window.addEventListener('scroll', function() {
            if (window.scrollX) window.scrollTo(0, window.scrollY);
          }, {passive: true});

          // Left/Right between the account menu and the language switch. The account menu opens when it
          // is focused and its items trap sideways movement, so step across explicitly.
          document.addEventListener('keydown', function(e) {
            if (e.keyCode !== 37 && e.keyCode !== 39) return;
            var lang = document.getElementById('tv-lang-toggle-btn');
            var ae = document.activeElement;
            if (!lang || !ae) return;
            var wrap = lang.closest('ul, .btn-wrap');
            if (!wrap) return;
            function shown(el) { var r = el.getBoundingClientRect(); return r.width > 0 && r.height > 0; }
            var lis = Array.prototype.filter.call(wrap.children, function(li) {
              return li.id !== 'tv-lang-li' && shown(li) && li.querySelector('a, button');
            });
            if (!lis.length) return;
            var last = lis[lis.length - 1];
            if (e.keyCode === 39 && ae !== lang && last.contains(ae)) {
              e.preventDefault();
              e.stopPropagation();
              lang.focus();
            } else if (e.keyCode === 37 && ae === lang) {
              e.preventDefault();
              e.stopPropagation();
              var t = last.querySelector('.box-dropdown-key, [tabindex]') || last.querySelector('a, button');
              if (t) t.focus();
            }
          }, true);
          function unfix(){
            try {
              var vw = window.innerWidth, vh = window.innerHeight;
              var xs = [vw * 0.5, vw * 0.25, vw * 0.75];
              for (var i = 0; i < xs.length; i++) {
                var stack = document.elementsFromPoint(xs[i], 4);
                for (var j = 0; j < stack.length; j++) {
                  var el = stack[j];
                  while (el && el !== document.body && el !== document.documentElement) {
                    var cs = getComputedStyle(el);
                    if (cs.position === 'fixed' || cs.position === 'sticky') {
                      var r = el.getBoundingClientRect();
                      if (r.top <= 8 && r.width >= vw * 0.6 && r.height <= vh * 0.4) {
                        el.style.setProperty('position', cs.position === 'fixed' ? 'absolute' : 'relative', 'important');
                      }
                    }
                    el = el.parentElement;
                  }
                }
              }
            } catch (e) {}
          }
          var pending = null;
          function schedule(){
            if (pending) return;
            pending = setTimeout(function(){ pending = null; unfix(); }, 150);
          }
          unfix();
          window.addEventListener('scroll', schedule, {passive: true});
          window.addEventListener('resize', schedule);
          new MutationObserver(schedule).observe(document.documentElement, {
            childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style']
          });
          setTimeout(unfix, 500);
          setTimeout(unfix, 1500);
        })();
    """.trimIndent()

    // Hides the Google "Select Language" widget, its banner and tooltips. The
    // translation itself keeps working; only the on-screen controls disappear.
    private val hideTranslateJs = """
        (function(){
          if (document.getElementById('tv-hide-translate')) return;
          var s = document.createElement('style');
          s.id = 'tv-hide-translate';
          s.textContent = '.goog-te-banner-frame,.goog-te-banner-frame.skiptranslate,iframe.skiptranslate,.goog-te-menu-frame,#google_translate_element,.goog-te-gadget,.goog-te-gadget-simple,.goog-te-balloon-frame,#goog-gt-tt,.goog-tooltip,.VIpgJd-ZVi9od-ORHb-OEVmcd,.VIpgJd-ZVi9od-aZ2wEe-wOHMyf{display:none !important;} body{top:0px !important; visibility:visible !important; opacity:1 !important;} .goog-text-highlight{background:none !important;box-shadow:none !important;}';
          (document.head || document.documentElement).appendChild(s);
        })();
    """.trimIndent()

    // Fallback: if the translate widget is present but not already on English, pick English.
    private val translateJs = """
        (function(){
          if (window.__tvTranslate) return;
          window.__tvTranslate = true;
          var tries = 0;
          var timer = setInterval(function(){
            tries++;
            var sel = document.querySelector('select.goog-te-combo');
            if (sel && sel.options.length > 1) {
              if (sel.value !== 'en') {
                sel.value = 'en';
                sel.dispatchEvent(new Event('change'));
              }
              if (sel.value === 'en') clearInterval(timer);
            }
            if (tries > 40) clearInterval(timer);
          }, 500);
        })();
    """.trimIndent()

    // Automatically loads the next page of content as the user scrolls near the bottom of desktop pages.
    private val infiniteScrollJs = """
        (function(){
          if (window.__tvInfiniteScroll) return;
          window.__tvInfiniteScroll = true;

          var loading = false, lastLoad = 0, lastKey = 0;
          // 2.69.0: a failed load waits before the next try (10 s, doubling up to 5 min) instead of trying again every
          // second, and nothing is asked for while the site's pause is on (assets/sitegate.js).
          var fails = 0, retryAt = 0;
          // While the filter bar narrows the list by title (window.__tvNarrowing), cards it removes leave the page short,
          // which used to trigger the next page, and the next, without end (a request every second, cards flashing at
          // the end). Then a page is only loaded after a key press, one page per press.
          window.addEventListener('keydown', function() { lastKey = Date.now(); }, true);

          function hidePagination() {
            var pagers = document.querySelectorAll('.pagination, .p-pagination, .pager');
            pagers.forEach(function(el) {
              el.style.display = 'none';
            });
          }

          function checkAndLoadNextPage() {
            if (loading) return;
            if (Date.now() < retryAt) return;
            if (window.__tvSiteGate && window.__tvSiteGate.blockedFor()) return;

            var scrollBottom = window.innerHeight + window.scrollY;
            var pageHeight = document.documentElement.scrollHeight || document.body.scrollHeight;

            if (pageHeight - scrollBottom > 800) return;
            if (window.__tvNarrowing && !(lastKey > lastLoad && Date.now() - lastKey < 5000)) return;

            var nextLink = document.querySelector('a[rel="next"], .pagination a.next, a.page-link[rel="next"]');
            if (!nextLink || !nextLink.href) return;

            var nextUrl = nextLink.href;
            loading = true;
            lastLoad = Date.now();

            (window.__tvFetch || fetch)(nextUrl)
              .then(function(res) {
                // An error page is not a page of results: keep the list as it is and try again later.
                if (!res.ok) throw 'http';
                return res.text();
              })
              .then(function(html) {
                fails = 0;
                var parser = new DOMParser();
                var doc = parser.parseFromString(html, 'text/html');

                var container = document.querySelector('.content-list, [class*="content-list"]');
                var newContainer = doc.querySelector('.content-list, [class*="content-list"]');

                if (container && newContainer) {
                  var newItems = Array.from(newContainer.children);
                  // which page these came from (2.75.0), for the page chip and the light placeholders
                  var pgNo = pageOf(nextUrl) || (lastPg + 1);
                  lastPg = Math.max(lastPg, pgNo);
                  newItems.forEach(function(item) {
                    var itemLink = item.querySelector('a[href*="/contents/"], a[href*="/set/"]') || item.querySelector('a[href]');
                    if (itemLink && itemLink.href) {
                      var rawHref = itemLink.getAttribute('href') || itemLink.href;
                      var match = rawHref.match(/(?:contents|set)\/(\d+)/);
                      if (match && match[1]) {
                        var id = match[1];
                        if (container.querySelector('a[href*="/' + id + '"]')) {
                          return;
                        }
                      } else {
                        if (container.querySelector('a[href="' + itemLink.href + '"]')) {
                          return;
                        }
                      }
                    }
                    item.setAttribute('data-tv-pg', String(pgNo));
                    container.appendChild(item);
                  });
                  winSoon();
                }

                var oldPagination = document.querySelector('.pagination, .p-pagination, .pager');
                var newPagination = doc.querySelector('.pagination, .p-pagination, .pager');
                if (oldPagination && newPagination) {
                  oldPagination.parentNode.replaceChild(newPagination, oldPagination);
                } else {
                  var nextNext = doc.querySelector('a[rel="next"]');
                  if (nextLink && nextNext) {
                    nextLink.href = nextNext.href;
                  } else if (nextLink) {
                    nextLink.parentNode.removeChild(nextLink);
                  }
                }

                hidePagination();
                loading = false;
              })
              .catch(function(err) {
                loading = false;
                fails++;
                retryAt = Date.now() + Math.min(300000, 10000 * Math.pow(2, fails - 1));
              });
          }

          // ---- Windowed scroll (2.75.0) -----------------------------------------------------------------------------
          // A long list used to keep every picture it had ever loaded, which is what runs a TV out of memory. Each card
          // now knows which page it came from. Once more than four pages are in the list, the pictures of cards more
          // than two pages away from the one in view are let go (the card keeps its place, size and text: a light
          // placeholder), and come back as soon as they are near again. A PAGE chip at the top right shows which page
          // is in view, from page 2 on.
          var FIRST_PG = pageOf(location.href) || 1, lastPg = FIRST_PG, BLANK = 'data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';
          function pageOf(u) { var m = /[?&]page=(\d+)/.exec(u || ''); return m ? parseInt(m[1], 10) : 0; }
          function listBox() { return document.querySelector('.content-list, [class*="content-list"]'); }
          function tagFirst() {
            var c = listBox();
            if (!c) return;
            Array.prototype.forEach.call(c.children, function(it) { if (!it.hasAttribute('data-tv-pg')) it.setAttribute('data-tv-pg', String(FIRST_PG)); });
          }
          function letGo(it) {
            if (it.__tvLight) return;
            it.__tvLight = true;
            Array.prototype.forEach.call(it.querySelectorAll('[style*="background-image"]'), function(el) {
              var bg = el.style.backgroundImage;
              if (!bg || bg === 'none') return;
              el.setAttribute('data-tv-bg', bg);
              el.style.backgroundImage = 'none';
            });
            Array.prototype.forEach.call(it.querySelectorAll('img'), function(im) {
              if (!im.src || im.src === BLANK) return;
              if (im.offsetHeight) im.style.height = im.offsetHeight + 'px';
              im.setAttribute('data-tv-src', im.src);
              if (im.srcset) { im.setAttribute('data-tv-srcset', im.srcset); im.removeAttribute('srcset'); }
              im.src = BLANK;
            });
          }
          function bringBack(it) {
            if (!it.__tvLight) return;
            it.__tvLight = false;
            Array.prototype.forEach.call(it.querySelectorAll('[data-tv-bg]'), function(el) {
              el.style.backgroundImage = el.getAttribute('data-tv-bg');
              el.removeAttribute('data-tv-bg');
            });
            Array.prototype.forEach.call(it.querySelectorAll('img[data-tv-src]'), function(im) {
              var ss = im.getAttribute('data-tv-srcset');
              if (ss) im.setAttribute('srcset', ss);
              im.src = im.getAttribute('data-tv-src');
              im.removeAttribute('data-tv-src');
              im.removeAttribute('data-tv-srcset');
              im.style.height = '';
            });
          }
          // the page in view: the focused card's, else the first card on screen
          function pageInView() {
            var ae = document.activeElement, it = ae && ae.closest ? ae.closest('[data-tv-pg]') : null;
            if (!it) {
              var c = listBox();
              if (!c) return FIRST_PG;
              var kids = c.children;
              for (var i = 0; i < kids.length; i++) {
                var r = kids[i].getBoundingClientRect();
                if (r.bottom > 0 && r.height > 0) { it = kids[i]; break; }
              }
            }
            return it ? (parseInt(it.getAttribute('data-tv-pg'), 10) || FIRST_PG) : FIRST_PG;
          }
          var chip = null;
          function paintChip(p) {
            if (p <= 1 || document.documentElement.classList.contains('tv-sm-open')) { if (chip) chip.style.display = 'none'; return; }
            if (!chip) {
              chip = document.createElement('div');
              chip.id = 'tv-pg-chip';
              chip.className = 'notranslate';
              chip.setAttribute('translate', 'no');
              chip.style.cssText = 'position:fixed; top:18px; right:24px; z-index:99500; background:#11171E; border:1px solid #2A323C; border-radius:999px; padding:7px 14px; font:800 13px Arial,Helvetica,sans-serif; letter-spacing:1px; color:#9AA6B4; pointer-events:none;';
              document.body.appendChild(chip);
            }
            var ja = document.cookie.indexOf('googtrans=/ja/ja') !== -1;
            chip.innerHTML = (ja ? 'ページ ' : 'PAGE ') + '<span style="color:#F4C242;">' + p + '</span>';
            chip.style.display = 'block';
          }
          function windowNow() {
            if (window.__tvRest && window.__tvRest()) return;
            var c = listBox();
            if (!c) return;
            tagFirst();
            var p = pageInView();
            paintChip(p);
            if (lastPg - FIRST_PG < 4) return;   // a short list keeps everything
            Array.prototype.forEach.call(c.children, function(it) {
              var pg = parseInt(it.getAttribute('data-tv-pg'), 10) || FIRST_PG;
              if (Math.abs(pg - p) > 2) letGo(it); else bringBack(it);
            });
          }
          var winQueued = false;
          function winSoon() {
            if (winQueued) return;
            winQueued = true;
            setTimeout(function() { winQueued = false; windowNow(); }, 150);
          }
          document.addEventListener('focusin', winSoon, true);
          window.addEventListener('scroll', winSoon, { passive: true });

          hidePagination();
          window.addEventListener('scroll', checkAndLoadNextPage, { passive: true });
          setInterval(checkAndLoadNextPage, 1000);
        })();
    """.trimIndent()

    // Automatically redirects from a video set page directly to Match 1 (first match of the set)
    private val redirectToFirstMatchJs = """
        (function(){
          if (window.__tvRedirectingToMatch1) return;
          
          var path = window.location.pathname;
          var isContentPage = path.indexOf('/contents/') !== -1;
          var isSetPage = !isContentPage && (
            path.indexOf('/set/') !== -1 || 
            path.indexOf('/box-contents-index/') !== -1 || 
            path.indexOf('/series/') !== -1 ||
            path.indexOf('/contents-set/') !== -1
          );
          
          if (!isSetPage) return;

          function findAndRedirect() {
            if (window.__tvRedirectingToMatch1) return;

            var containers = document.querySelectorAll('.content-list, .box-contents-list, .box-contents, .container.box-main, main, body');
            var targetLink = null;

            for (var i = 0; i < containers.length; i++) {
              var c = containers[i];
              var links = Array.from(c.querySelectorAll('a[href*="/contents/"]')).filter(function(a) {
                return !a.closest('.box-related, .ttl-related, .related-title, .slick-slider, [class*="related"]');
              });

              if (links.length > 0) {
                var contentItems = [];
                var seenHref = {};
                links.forEach(function(a) {
                  var m = a.href.match(/\/contents\/(\d+)/);
                  if (m && !seenHref[a.href]) {
                    seenHref[a.href] = true;
                    var card = a.closest('.content-list-item, .sub-category-list-item, li, article') || a;
                    contentItems.push({ href: a.href, id: parseInt(m[1], 10), title: (card.textContent || '').replace(/\s+/g, ' ').trim() });
                  }
                });

                if (contentItems.length > 0) {
                  // Start with the first match on the card: the top of the list, or the bottom when
                  // this set lists its main event first (see setorder.js)
                  var so = window.__tvSetOrder;
                  var setId = so ? so.setKey(path) : '';
                  var dec = so ? so.forSet(setId, contentItems.map(function(x) { return { id: x.id, t: x.title }; })) : { flip: true, sure: false };
                  var flip = dec.flip;
                  var startItem = flip ? contentItems[contentItems.length - 1] : contentItems[0];
                  var endItem = flip ? contentItems[0] : contentItems[contentItems.length - 1];
                  targetLink = startItem.href;
                  // The first video shows the set order card (assets/setcard.js).
                  if (so && contentItems.length > 1) {
                    try {
                      sessionStorage.setItem('tvSetStartV1', JSON.stringify({
                        set: setId, at: Date.now(), n: contentItems.length, flip: flip, sure: dec.sure, why: dec.why,
                        start: { id: startItem.id, href: startItem.href, t: startItem.title },
                        end: { id: endItem.id, href: endItem.href, t: endItem.title }
                      }));
                    } catch (e) {}
                  }
                  break;
                }
              }
            }

            if (targetLink && targetLink !== window.location.href) {
              window.__tvRedirectingToMatch1 = true;
              document.documentElement.style.opacity = '0';
              window.location.replace(targetLink);
            }
          }

          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', findAndRedirect);
          } else {
            findAndRedirect();
          }
          
          var timer = setInterval(findAndRedirect, 100);
          setTimeout(function() { 
            clearInterval(timer); 
          }, 3000);
        })();
    """.trimIndent()

    // Reverses the order of the first video carousel below the player on content pages so Match 1 is on the left
    private val reverseFirstCarouselJs = """
        (function(){
          if (window.__tvReverseCarouselDone) return;
          var path = window.location.pathname;
          if (path.indexOf('/contents/') === -1) return;

          function doReverse() {
            var $ = window.jQuery || window.$;
            var carousels = document.querySelectorAll('.content-list.js-list-slide, .js-list-slide');
            if (!carousels.length) return;

            var firstCarousel = carousels[0];
            if (firstCarousel.__tvReversed) return;

            var items = Array.from(firstCarousel.querySelectorAll('.content-list-item, .sub-category-list-item')).filter(function(el) {
              return !el.classList.contains('slick-cloned');
            });

            if (items.length < 2) return;

            firstCarousel.__tvReversed = true;
            window.__tvReverseCarouselDone = true;

            var so = window.__tvSetOrder;
            var flip = so ? so.forSet(so.setKey(path), items.map(function(el) {
              var a = el.querySelector('a[href*="/contents/"]');
              var m = a ? a.getAttribute('href').match(/\/contents\/(\d+)/) : null;
              return { id: m ? parseInt(m[1], 10) : 0, t: el.textContent.replace(/\s+/g, ' ').trim() };
            })).flip : true;
            window.__tvSetFlip = flip;

            var isSlick = $ && $(firstCarousel).hasClass('slick-initialized');
            if (isSlick) {
              try { $(firstCarousel).slick('unslick'); } catch(e) {}
            }

            if (flip) {
              items.reverse().forEach(function(item) {
                firstCarousel.appendChild(item);
              });
            }

            if ($ && typeof $(firstCarousel).slick === 'function') {
              try {
                $(firstCarousel).slick({
                  dots: false,
                  infinite: false,
                  speed: 300,
                  slidesToShow: 4,
                  slidesToScroll: 2,
                  prevArrow: '<a class="custum-prevBtn btn-theme" href="#"><i class="fa fa-angle-left"></i></a>',
                  nextArrow: '<a class="custum-nextBtn btn-theme" href="#"><i class="fa fa-angle-right"></i></a>',
                  responsive: [
                    { breakpoint: 1200, settings: { slidesToShow: 3, slidesToScroll: 2 } },
                    { breakpoint: 768, settings: { slidesToShow: 2, slidesToScroll: 1 } }
                  ]
                });
              } catch(e) {}
            }
          }

          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', doReverse);
          } else {
            doReverse();
          }

          var timer = setInterval(doReverse, 300);
          setTimeout(function() { clearInterval(timer); }, 4000);
        })();
    """.trimIndent()

    private fun getResourceBase64(resId: Int): String {
        return try {
            val bytes = resources.openRawResource(resId).use { it.readBytes() }
            "data:image/png;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    // The styles script is built once per language and kept (2.73.0): building it re-read the logo, re-encoded it and
    // re-encoded 28 KB of CSS on every injection.
    private var tvStylesJs = ""
    private var tvStylesLang = ""
    // 3.1.0 (Fire TV), 3.1.1 every TV (docs/DESIGN.md, Focus looks): the same single gold focus ring, without the soft glow
    // around it.
    // A 16 px blurred glow is one of the costliest things to paint, and it is painted again on every focus move and scroll
    // step; the Fire TV sticks have the weakest graphics of the TVs in use. The selector carries the page's id three times so it outranks every
    // focus rule in the app's and the site's styles; the hero and the language switch keep their solid rings.
    private val fireTvLiteJs = """
        (function(){
          var d = document.documentElement;
          if (!d || document.getElementById('tv-lite-style')) return;
          if (d.id && d.id !== 'tvlite') return;
          d.id = 'tvlite';
          var R = '#tvlite#tvlite#tvlite ';
          var st = document.createElement('style');
          st.id = 'tv-lite-style';
          st.textContent =
            R + ':focus, ' + R + ':focus *, ' + R + 'article:focus-within, ' + R + '.tile-inner:focus-within{box-shadow:none !important;}' +
            R + 'a.tv-hero-card:focus{box-shadow:0 0 0 2px #000000, 0 0 0 5px #F4C242 !important;}' +
            R + '#tv-lang-toggle-btn:focus{box-shadow:0 0 0 3px rgba(255, 179, 71, 0.55) !important;}';
          (document.head || d).appendChild(st);
        })();
    """.trimIndent()

    private fun injectCustomTvStyles(view: WebView, lapMark: Boolean = false) {
        val lang = getSavedLanguage()
        if (tvStylesJs.isEmpty() || tvStylesLang != lang) {
            tvStylesJs = buildCustomTvStylesJs(lang)
            tvStylesLang = lang
        }
        view.evaluateJavascript(if (lapMark) "window.__tvLapS=performance.now();\n" + tvStylesJs else tvStylesJs, null)
    }

    private fun buildCustomTvStylesJs(activeLang: String): String {
        val logoUri = getResourceBase64(R.drawable.header_logo)
        val encodedCss = java.net.URLEncoder.encode(TV_RAW_CSS, "UTF-8").replace("+", "%20")

        val js = """
            (function(){
              try {
                // Inject CSS
                if (window.__tvSub) window.__tvSubT = performance.now();   // 3.6.13: marks sCss, sRest and sDom (page_ready menu_top)
                if (!document.getElementById('tv-app-style')) {
                  var s = document.createElement('style');
                  s.id = 'tv-app-style';
                  s.textContent = decodeURIComponent('$encodedCss');
                  (document.head || document.documentElement).appendChild(s);
                }
                if (window.__tvSub) window.__tvSub('sCss');
                if (!document.getElementById('tv-top-btn-style')) {
                  var topStyle = document.createElement('style');
                  topStyle.id = 'tv-top-btn-style';
                  topStyle.textContent = '#toTopBtn,.TopBtn,a.TopBtn,[class*="TopBtn"],[class*="topBtn"],[id*="toTop"],[id*="ToTop"]{display:none !important;visibility:hidden !important;opacity:0 !important;width:0 !important;height:0 !important;min-height:0 !important;max-height:0 !important;margin:0 !important;padding:0 !important;pointer-events:none !important;position:absolute !important;left:-9999px !important;}#toTopBtn::before,.TopBtn::before,a.TopBtn::before,#toTopBtn::after,.TopBtn::after,a.TopBtn::after{content:none !important;display:none !important;}';
                  (document.head || document.documentElement).appendChild(topStyle);
                }

                function applyDomCustomizations() {
                  try {
                    // Universal Header Branding Logo Replacement
                    var logoUriStr = '$logoUri';
                    if (logoUriStr) {
                      var siteLogos = document.querySelectorAll('h1 a img, .nav-inner h1 img, .box-header .nav-inner img, header a img, .logo img, [class*="logo"] img');
                      siteLogos.forEach(function(img) {
                        if (img.src !== logoUriStr) {
                          img.src = logoUriStr;
                          img.srcset = '';
                          img.removeAttribute('srcset');
                          img.style.maxHeight = '42px';
                          img.style.width = 'auto';
                          img.style.objectFit = 'contain';
                        }
                      });
                    }

                    // Search input placeholder & language adaptation
                    var isJa = ('$activeLang' === 'ja');
                    var searchInputs = document.querySelectorAll('input[name="q[keyword]"], input[placeholder*="keyword"], input[placeholder*="キーワード"], input[placeholder*="SEARCH"], input[placeholder*="検索"]');
                    searchInputs.forEach(function(inp) {
                      inp.setAttribute('placeholder', isJa ? '検索' : 'SEARCH');
                    });

                    // Header section dropdown
                    var globalNav = document.querySelector('.global-nav-list.global-nav');
                    var searchForm = document.querySelector('form.form-inline, .input-group');

                    if (searchForm && searchForm.parentNode) {
                      var flexWrapper = document.getElementById('tv-header-flex-wrapper');
                      if (!flexWrapper) {
                        flexWrapper = document.createElement('div');
                        flexWrapper.id = 'tv-header-flex-wrapper';
                        searchForm.parentNode.insertBefore(flexWrapper, searchForm);
                        flexWrapper.appendChild(searchForm);
                      }

                      if (globalNav && !document.getElementById('tv-section-select')) {
                        var select = document.createElement('select');
                        select.id = 'tv-section-select';

                        var defaultOpt = document.createElement('option');
                        defaultOpt.id = 'tv-section-default-opt';
                        defaultOpt.value = '';
                        defaultOpt.disabled = true;
                        defaultOpt.selected = true;
                        defaultOpt.textContent = isJa ? 'カテゴリー' : 'CATEGORIES';
                        select.appendChild(defaultOpt);

                        var links = globalNav.querySelectorAll('a');
                        links.forEach(function(link) {
                          var txt = link.textContent.trim();
                          if (txt && link.href) {
                            var opt = document.createElement('option');
                            opt.value = link.href;
                            opt.textContent = txt;
                            select.appendChild(opt);
                          }
                        });

                        select.addEventListener('change', function() {
                          if (this.value) window.location.href = this.value;
                        });

                        // Fire TV draws the page's own pop-up list with almost no focus highlight, so it
                        // uses the app's list instead (same look as the Sony TV's list, no radio buttons).
                        if (window.AndroidHost && window.AndroidHost.useNativePicker && window.AndroidHost.useNativePicker()) {
                          var openPicker = function(e) {
                            e.preventDefault();
                            e.stopPropagation();
                            var now = Date.now();
                            if (window.__tvPickerAt && now - window.__tvPickerAt < 600) return;
                            window.__tvPickerAt = now;
                            var labels = [];
                            for (var oi = 0; oi < select.options.length; oi++) {
                              if (!select.options[oi].disabled) labels.push(select.options[oi].textContent.trim());
                            }
                            window.AndroidHost.pickSection(JSON.stringify(labels));
                          };
                          select.addEventListener('mousedown', openPicker, true);
                          select.addEventListener('click', openPicker, true);
                          select.addEventListener('keydown', function(e) {
                            if (e.keyCode === 13 || e.keyCode === 23 || e.keyCode === 32) openPicker(e);
                          }, true);
                          window.__tvPickSection = function(n) {
                            var c = 0;
                            for (var oi = 0; oi < select.options.length; oi++) {
                              if (select.options[oi].disabled) continue;
                              if (c === n) {
                                select.selectedIndex = oi;
                                select.dispatchEvent(new Event('change', { bubbles: true }));
                                return;
                              }
                              c++;
                            }
                          };
                        }

                        flexWrapper.appendChild(select);
                      }

                      // Favorites Heart Button (To the right of Category Dropdown and left of Login/Profile)
                      var sectionSelect = document.getElementById('tv-section-select');
                      var favBtn = document.getElementById('tv-fav-header-btn');
                      if (!favBtn) {
                        favBtn = document.createElement('a');
                        favBtn.id = 'tv-fav-header-btn';
                        favBtn.className = 'notranslate';
                        favBtn.setAttribute('translate', 'no');
                        favBtn.href = 'https://www.stardom-world.com/mypage/favorites';
                        if (sectionSelect && sectionSelect.nextSibling) {
                          flexWrapper.insertBefore(favBtn, sectionSelect.nextSibling);
                        } else {
                          flexWrapper.appendChild(favBtn);
                        }
                      } else if (sectionSelect && favBtn.previousSibling !== sectionSelect) {
                        if (sectionSelect.nextSibling) {
                          flexWrapper.insertBefore(favBtn, sectionSelect.nextSibling);
                        } else {
                          flexWrapper.appendChild(favBtn);
                        }
                      }
                      var currentLang = '$activeLang';
                      favBtn.innerHTML = (currentLang === 'ja') ? '♥ お気に入り' : '♥ Favorites';

                      // Remove old favLi if present
                      var oldFavLi = document.getElementById('tv-fav-li');
                      if (oldFavLi && oldFavLi.parentNode) {
                        oldFavLi.parentNode.removeChild(oldFavLi);
                      }

                      var btnWrap = document.querySelector('.global-nav-list.btn-wrap, .btn-wrap, header .text-right.float-r');
                      if (btnWrap) {
                        // Language toggle button
                        var langLi = document.getElementById('tv-lang-li');
                        if (!langLi) {
                          langLi = document.createElement('li');
                          langLi.id = 'tv-lang-li';
                          langLi.style.setProperty('display', 'flex', 'important');
                          langLi.style.setProperty('align-items', 'center', 'important');
                          langLi.style.setProperty('height', '44px', 'important');
                          langLi.style.setProperty('margin-left', '8px', 'important');
                          btnWrap.appendChild(langLi);
                        }

                        var langBtn = document.getElementById('tv-lang-toggle-btn');
                        if (!langBtn) {
                          langBtn = document.createElement('button');
                          langBtn.id = 'tv-lang-toggle-btn';
                          langBtn.className = 'notranslate';
                          langBtn.setAttribute('translate', 'no');
                          langLi.appendChild(langBtn);
                        }
                        // A two-position switch: EN | 日本語, the active language filled in gold.
                        if (langBtn.getAttribute('data-lang') !== currentLang) {
                          langBtn.setAttribute('data-lang', currentLang);
                          while (langBtn.firstChild) langBtn.removeChild(langBtn.firstChild);
                          var optEn = document.createElement('span');
                          optEn.className = 'tv-lang-opt' + (currentLang === 'ja' ? '' : ' tv-lang-on');
                          optEn.textContent = 'EN';
                          var optJa = document.createElement('span');
                          optJa.className = 'tv-lang-opt' + (currentLang === 'ja' ? ' tv-lang-on' : '');
                          optJa.textContent = '日本語';
                          langBtn.appendChild(optEn);
                          langBtn.appendChild(optJa);
                        }
                        // Account menu: never drops down by itself; OK / click on the name opens the app's
                        // list (same as the category list), shown in the middle of the page.
                        // The account menu exists only when signed in: a name label (.box-dropdown-key) and a
                        // hidden panel (.dropdown-container) holding the links.
                        var acctLi = null;
                        var acctMenu = null;
                        var acctToggle = btnWrap.querySelector('.box-dropdown-key');
                        if (acctToggle) {
                          var host = acctToggle.parentElement;
                          while (host && host.parentElement !== btnWrap && host !== btnWrap) host = host.parentElement;
                          acctLi = (host && host !== btnWrap) ? host : acctToggle.parentElement;
                          acctMenu = acctLi.querySelector('.dropdown-container') ||
                            Array.prototype.filter.call(acctLi.querySelectorAll('ul, div'), function(x) {
                              return x.querySelectorAll('a').length >= 2 && !x.contains(acctToggle);
                            }).pop() || null;
                          if (!acctMenu && !window.__tvAcctWarned && window.AndroidHost && window.AndroidHost.logDebug) {
                            window.__tvAcctWarned = true;
                            window.AndroidHost.logDebug('Account menu list not found');
                          }
                        }
                        if (acctLi && acctMenu && acctToggle && !acctLi.getAttribute('data-tv-acct') && window.AndroidHost && window.AndroidHost.pickAccountItem) {
                          {
                            acctLi.setAttribute('data-tv-acct', '1');
                            acctMenu.classList.add('tv-acct-menu');
                            if (!acctToggle.hasAttribute('tabindex')) acctToggle.setAttribute('tabindex', '0');
                            var openAcct = function(e) {
                              e.preventDefault();
                              e.stopPropagation();
                              var nowA = Date.now();
                              if (window.__tvAcctAt && nowA - window.__tvAcctAt < 600) return;
                              window.__tvAcctAt = nowA;
                              var items = Array.prototype.filter.call(acctMenu.querySelectorAll('a'), function(x) {
                                return (x.textContent || '').trim().length > 0;
                              });
                              window.__tvAcctItems = items;
                              window.AndroidHost.pickAccountItem(JSON.stringify(items.map(function(x) { return x.textContent.trim(); })));
                            };
                            acctToggle.addEventListener('mousedown', openAcct, true);
                            acctToggle.addEventListener('click', openAcct, true);
                            acctToggle.addEventListener('keydown', function(e) {
                              if (e.keyCode === 13 || e.keyCode === 23 || e.keyCode === 32) openAcct(e);
                            }, true);
                            window.__tvPickAccount = function(n) {
                              var it = (window.__tvAcctItems || [])[n];
                              if (it) it.click();
                            };
                          }
                        }
                        langBtn.onclick = function(e) {
                          e.preventDefault();
                          e.stopPropagation();
                          var nextLang = (currentLang === 'ja') ? 'en' : 'ja';
                          if (window.AndroidHost && typeof window.AndroidHost.toggleLanguage === 'function') {
                            window.AndroidHost.toggleLanguage(nextLang);
                          }
                        };
                      }
                    }

                    // ---- Single-row header: logo | search + category + favorites | account buttons ----
                    if (flexWrapper && btnWrap) {
                      // Favorites only when signed in (the "Log in" / "New registration" buttons mean signed out)
                      var hdrText = btnWrap.textContent || '';
                      var loggedOut = /log\s*in|ログイン|new registration|新規/i.test(hdrText) ||
                        !!btnWrap.querySelector('a[href*="login"], a[href*="sign_in"], a[href*="signin"]');
                      if (favBtn) {
                        if (loggedOut) favBtn.style.setProperty('display', 'none', 'important');
                        else favBtn.style.removeProperty('display');
                      }

                      var commonAncestor = function(x, y) {
                        var n = x;
                        while (n && !n.contains(y)) n = n.parentElement;
                        return n;
                      };
                      var rowEl = commonAncestor(flexWrapper, btnWrap);
                      var logoEl = document.querySelector('h1 a img, .nav-inner h1 img, header a img, .logo img');
                      if (rowEl && logoEl) rowEl = commonAncestor(rowEl, logoEl) || rowEl;

                      if (rowEl && rowEl !== document.body && rowEl !== document.documentElement && rowEl.closest('header, .box-header, .nav-inner, .header')) {
                        var rs = rowEl.style;
                        rs.setProperty('display', 'flex', 'important');
                        rs.setProperty('flex-wrap', 'nowrap', 'important');
                        rs.setProperty('align-items', 'center', 'important');
                        rs.setProperty('gap', '16px', 'important');
                        rs.setProperty('height', 'auto', 'important');
                        rs.setProperty('min-height', '64px', 'important');

                        Array.from(rowEl.children).forEach(function(child) {
                          child.style.setProperty('float', 'none', 'important');
                          child.style.setProperty('position', 'static', 'important');
                          child.style.setProperty('margin-top', '0', 'important');
                          child.style.setProperty('margin-bottom', '0', 'important');
                          child.style.setProperty('width', 'auto', 'important');
                          if (child.contains(flexWrapper)) {
                            child.style.setProperty('flex', '0 1 auto', 'important');
                            child.style.setProperty('min-width', '0', 'important');
                            child.style.setProperty('margin-right', '24px', 'important');
                          } else if (child.contains(btnWrap)) {
                            child.style.setProperty('flex', '0 0 auto', 'important');
                            child.style.setProperty('margin-left', 'auto', 'important');
                            child.style.setProperty('padding-left', '24px', 'important');
                            child.style.setProperty('text-align', 'right', 'important');
                          } else {
                            child.style.setProperty('flex', '0 0 auto', 'important');
                            child.style.setProperty('margin-right', '24px', 'important');
                          }
                        });

                        var bs = btnWrap.style;
                        bs.setProperty('display', 'flex', 'important');
                        bs.setProperty('flex-wrap', 'nowrap', 'important');
                        bs.setProperty('align-items', 'center', 'important');
                        bs.setProperty('gap', '12px', 'important');
                        bs.setProperty('float', 'none', 'important');
                        bs.setProperty('margin', '0 0 0 24px', 'important');
                        bs.setProperty('padding', '0', 'important');
                        bs.setProperty('list-style', 'none', 'important');
                        Array.from(btnWrap.children).forEach(function(li) {
                          li.style.setProperty('float', 'none', 'important');
                          li.style.setProperty('display', 'flex', 'important');
                          li.style.setProperty('align-items', 'center', 'important');
                          li.style.setProperty('height', '44px', 'important');
                          li.style.setProperty('padding-top', '0', 'important');
                          li.style.setProperty('padding-bottom', '0', 'important');
                          li.style.setProperty('margin', '0 6px', 'important');
                          li.style.setProperty('white-space', 'nowrap', 'important');
                          li.style.setProperty('max-width', 'none', 'important');
                          li.style.setProperty('width', 'auto', 'important');

                          Array.from(li.querySelectorAll('*')).forEach(function(sub) {
                            sub.style.setProperty('white-space', 'nowrap', 'important');
                            sub.style.setProperty('max-width', 'none', 'important');
                            sub.style.setProperty('width', 'auto', 'important');
                            sub.style.setProperty('overflow', 'visible', 'important');
                            sub.style.setProperty('word-break', 'normal', 'important');
                          });

                          if (li.id === 'tv-lang-li' || li.querySelector('#tv-lang-toggle-btn')) {
                            li.style.setProperty('margin-left', 'auto', 'important');
                            li.style.setProperty('padding-left', '16px', 'important');
                          }
                        });

                        // The box holding the buttons is the same 44px band as the search and category boxes.
                        var btnHolder = btnWrap.parentElement;
                        if (btnHolder && btnHolder !== rowEl) {
                          btnHolder.style.setProperty('display', 'flex', 'important');
                          btnHolder.style.setProperty('align-items', 'center', 'important');
                          btnHolder.style.setProperty('height', '44px', 'important');
                          btnHolder.style.setProperty('padding-top', '0', 'important');
                          btnHolder.style.setProperty('padding-bottom', '0', 'important');
                        }
                        btnWrap.style.setProperty('height', '44px', 'important');

                        // Logo: half the distance from the left edge it had before.
                        var logoChild = null;
                        Array.from(rowEl.children).forEach(function(ch) { if (logoEl && ch.contains(logoEl)) logoChild = ch; });
                        if (logoChild) {
                          logoChild.style.setProperty('margin-left', '0', 'important');
                          var logoLeft = logoEl.getBoundingClientRect().left;
                          if (logoLeft > 4) logoChild.style.setProperty('margin-left', (-logoLeft / 2).toFixed(1) + 'px', 'important');
                        }

                        // Long account names: more than 8 characters before "-san" are cut short.
                        var keyEl = btnWrap.querySelector('.box-dropdown-key');
                        if (keyEl) {
                          var tw = document.createTreeWalker(keyEl, NodeFilter.SHOW_TEXT, null, false);
                          var tn;
                          while ((tn = tw.nextNode())) {
                            var raw = tn.nodeValue || '';
                            if (!raw.trim()) continue;
                            var mm = raw.match(/^(\s*)(.+?)(\s*[-\u2010]?\s*(?:san|\u3055\u3093))?(\s*)$/i);
                            if (mm) {
                              var nameChars = Array.from(mm[2]);
                              if (nameChars.length > 8 && mm[2].indexOf('\u2026') < 0) {
                                tn.nodeValue = mm[1] + nameChars.slice(0, 8).join('') + '\u2026' + (mm[3] || '') + mm[4];
                              }
                            }
                            break;
                          }
                        }
                      }
                    }

                    // Auto-play video (HTML5 video & Vimeo iframe)
                    var vList = document.querySelectorAll('video');
                    vList.forEach(function(v) {
                      if (v && v.paused && !v.__tvAutoPlayed) {
                        v.autoplay = true;
                        var playPromise = v.play();
                        if (playPromise !== undefined && playPromise !== null) {
                          playPromise.then(function() {
                            v.__tvAutoPlayed = true;
                          }).catch(function() {
                            v.muted = true;
                            v.play().catch(function(){});
                            v.__tvAutoPlayed = true;
                          });
                        } else {
                          v.__tvAutoPlayed = true;
                        }
                      }
                    });

                    var vimeoIframes = document.querySelectorAll('iframe[src*="vimeo.com"], iframe[src*="player"]');
                    vimeoIframes.forEach(function(iframe) {
                      if (!iframe.getAttribute('allow') || !iframe.getAttribute('allow').includes('autoplay')) {
                        iframe.setAttribute('allow', 'autoplay; fullscreen');
                        iframe.setAttribute('allowfullscreen', 'true');
                      }
                      if (iframe.src && iframe.src.indexOf('vimeo.com') !== -1 && (iframe.src.indexOf('autoplay=1') === -1 || iframe.src.indexOf('controls=0') === -1)) {
                        var extra = '';
                        if (iframe.src.indexOf('autoplay=1') === -1) extra = 'autoplay=1&autopause=0&muted=0';
                        // The page's own control bar (under the picture) replaces the player's.
                        if (iframe.src.indexOf('controls=0') === -1) extra += (extra ? '&' : '') + 'controls=0';
                        var sep = iframe.src.indexOf('?') !== -1 ? '&' : '?';
                        iframe.src = iframe.src + sep + extra;
                      }
                      if (iframe.contentWindow && !iframe.__tvPlaySent) {
                        try {
                          iframe.contentWindow.postMessage('{"method":"play"}', '*');
                          iframe.__tvPlaySent = true;
                        } catch(e) {}
                      }
                    });

                    // Normalize card elements so ONLY the thumbnail image box is interactive
                    var allArticles = document.querySelectorAll('article, .content-list-item');
                    allArticles.forEach(function(art) {
                      art.setAttribute('tabindex', '-1');

                      var thumbBox = art.querySelector('.content-thumbnail-box, .content-thumbnail');
                      var thumbLink = art.querySelector('.content-thumbnail a[href], a[href*="/contents/"], a[href*="/set/"]');

                      if (thumbLink) {
                        thumbLink.classList.add('tv-thumbnail-link');
                        thumbLink.setAttribute('tabindex', '0');
                        thumbLink.style.setProperty('display', 'block', 'important');
                      }

                      // One stop per card: the thumbnail link. (A second stop on the box inside it made
                      // each card take several presses to pass.)
                      if (thumbBox) {
                        thumbBox.setAttribute('tabindex', thumbLink ? '-1' : '0');
                      }

                      var infoBox = art.querySelector('.content-info-box');
                      if (infoBox) {
                        infoBox.setAttribute('tabindex', '-1');
                        infoBox.style.setProperty('pointer-events', 'none', 'important');
                        var titleLinks = infoBox.querySelectorAll('a, h1, h2, h3, h4');
                        titleLinks.forEach(function(tl) {
                          tl.setAttribute('tabindex', '-1');
                          tl.style.setProperty('pointer-events', 'none', 'important');
                        });
                      }

                      var badges = art.querySelectorAll('.label-set, .tag, [class*="label"], [class*="tag"]');
                      badges.forEach(function(b) {
                        b.setAttribute('tabindex', '-1');
                        b.style.setProperty('pointer-events', 'none', 'important');
                      });
                    });

                    // Remove Return-To-Top button completely
                    var topBtns = document.querySelectorAll('#toTopBtn, .TopBtn, a.TopBtn, [class*="TopBtn"], [class*="topBtn"], [id*="toTop"], [id*="ToTop"]');
                    topBtns.forEach(function(btn) {
                      btn.style.setProperty('display', 'none', 'important');
                      btn.style.setProperty('visibility', 'hidden', 'important');
                      btn.style.setProperty('height', '0px', 'important');
                      btn.style.setProperty('width', '0px', 'important');
                      if (btn.parentNode) {
                        try { btn.parentNode.removeChild(btn); } catch(e) {}
                      }
                    });
                  } catch(e) {}
                }

                    // Scoped content page gap tightening & Match Title / Related Videos heading removal
                    if (window.location.pathname.indexOf('/contents/') !== -1) {
                      var matchH1s = document.querySelectorAll('h1.ttl-lg, .box-content > h1');
                      matchH1s.forEach(function(h1) {
                        h1.style.setProperty('display', 'none', 'important');
                      });

                      var allH2s = document.querySelectorAll('h1, h2, h3, h4, .ttl-md, .ttl-related, .related-title, .box-related-ttl');
                      allH2s.forEach(function(el) {
                        var txt = (el.textContent || '').trim().toLowerCase();
                        if (txt === 'related videos' || txt === '関連動画' || txt === '関連コンテンツ' || txt === 'related content' || el.classList.contains('ttl-related') || el.classList.contains('related-title')) {
                          el.style.setProperty('display', 'none', 'important');
                        }
                      });
                    }
                    // Track mouse client coordinates
                    if (!window.__tvHoverInspectorAttached) {
                      window.__tvHoverInspectorAttached = true;
                      document.addEventListener('mousemove', function(e) {
                        window.__tvLastMouseX = e.clientX;
                        window.__tvLastMouseY = e.clientY;
                      }, true);
                    }

                    // 3.6.13: the first pass (and its timer) once the app's scripts are all in, not here: it reads the
                    // logo's place, which made the browser lay the whole page out with every script still to come
                    // (most of a cold start's 1.6 s "styles" lap). The style sheet above still goes in now.
                    var domGo = function() {
                    if (domGo.done) return;
                    domGo.done = true;
                    if (window.__tvSub) window.__tvSubT = performance.now();
                    applyDomCustomizations();
                    if (window.__tvSub) window.__tvSub('sDom');
                    if (!window.__tvDomTimer) {
                      // 2.74.0: every 300 ms for the first 8 s of a page, while it settles; then whenever the page
                      // changes (at most once a frame) plus every 1 s as a safety net. Nothing while the page can't be
                      // seen (window.__tvRest: background or full screen video).
                      var domT0 = Date.now(), domQueued = false;
                      var domTick = function() { if (window.__tvRest && window.__tvRest()) return; applyDomCustomizations(); };
                      window.__tvDomTimer = setInterval(function() {
                        if (Date.now() - domT0 > 8000) {
                          clearInterval(window.__tvDomTimer);
                          window.__tvDomTimer = setInterval(domTick, 1000);
                          try {
                            new MutationObserver(function() {
                              if (domQueued) return;
                              domQueued = true;
                              requestAnimationFrame(function() { domQueued = false; domTick(); });
                            }).observe(document.body || document.documentElement, { childList: true, subtree: true });
                          } catch (e) {}
                          return;
                        }
                        domTick();
                      }, 300);
                    }
                    };
                    if (window.__tvInjectedAll === true) setTimeout(domGo, 0); else (window.__tvAfterInject = window.__tvAfterInject || []).push(domGo);
                    setTimeout(domGo, 8000);   // in case the last script never comes
                    if (window.__tvSub) window.__tvSub('sRest');
              } catch(e) {}
            })();
        """.trimIndent()

        return js
    }

    private fun viewportJs(): String {
        val scale = resources.displayMetrics.widthPixels / (LAYOUT_WIDTH * density)
        val content =
            "width=$LAYOUT_WIDTH, initial-scale=$scale, minimum-scale=$scale, " +
                "maximum-scale=$scale, user-scalable=no"
        return """
            (function(){
              var desired = '__CONTENT__';
              function apply(){
                var m = document.querySelector('meta[name=viewport]');
                if (!m) {
                  if (!document.head) return;
                  m = document.createElement('meta');
                  m.setAttribute('name', 'viewport');
                  document.head.appendChild(m);
                }
                if (m.getAttribute('content') !== desired) m.setAttribute('content', desired);
              }
              apply();
              if (!window.__tvViewportObserver && document.head) {
                window.__tvViewportObserver = new MutationObserver(apply);
                window.__tvViewportObserver.observe(document.head, {
                  childList: true, subtree: true, attributes: true,
                  attributeFilter: ['content', 'name']
                });
              }
            })();
        """.trimIndent().replace("__CONTENT__", content)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The screen is kept on only while a video plays (assets/keepawake.js); otherwise Google TV's ambient mode can start.
        metrics = Metrics(this)
        scopeIndexWarm()   // 3.4.0: the StarScope cards by id, ready before the first page asks
        scheduleWarm()   // 3.6.16: the merged schedule, ready before the first page asks
        density = resources.displayMetrics.density
        // The schedule refresh runs from onResume, which always follows onCreate.

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        webView = WebView(this)
        // the app's page colour (#0B1118, as on the app-drawn pages) shows while a page loads; the root behind it
        // stays black for full-screen video
        webView.setBackgroundColor(0xFF0B1118.toInt())
        // Fire OS renders WebView video black / mis-sized with a forced hardware layer; leave it default there.
        if (!isFireTv()) webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.addJavascriptInterface(webAppInterface, "AndroidHost")
        homeEarlyAtStart(webView)
        root.addView(
            webView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Plain cover for app-drawn pages (2.70.1), directly above the page and below everything else.
        appCover = View(this).apply {
            setBackgroundColor(0xFF0B1118.toInt())
            isFocusable = false
            isClickable = false
            visibility = View.GONE
        }
        root.addView(
            appCover,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Wand cursor, drawn above the page.
        val cursorPx = (CURSOR_DP * density).toInt()
        cursorView = ImageView(this).apply {
            setImageResource(R.drawable.cursor_wand)
            scaleType = ImageView.ScaleType.FIT_XY
            isFocusable = false
            visibility = View.INVISIBLE
        }
        root.addView(cursorView, FrameLayout.LayoutParams(cursorPx, cursorPx))

        // Transition overlay for page loading
        transitionOverlay = FrameLayout(this).apply {
            setBackgroundColor(0xFF0B1118.toInt())
            isClickable = true
            visibility = View.GONE
            alpha = 0f
        }
        transitionView = TransitionOverlayView(
            this,
            BitmapFactory.decodeResource(resources, R.drawable.cursor_wand),
            density,
            HOT_X,
            HOT_Y
        )
        transitionOverlay.addView(
            transitionView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            transitionOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Splash with the logo (app page colour), drawn above everything until the page is ready.
        splashView = FrameLayout(this).apply {
            setBackgroundColor(0xFF0B1118.toInt())
            isClickable = true
            clipChildren = false
        }
        splashLogo = ImageView(this).apply {
            setImageResource(R.drawable.splash_logo)
            adjustViewBounds = true
            alpha = 0f
        }

        splashView.addView(
            splashLogo,
            FrameLayout.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.6f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        // Gold progress bar with the wand riding its tip, directly under the logo.
        val splashLogoW = (resources.displayMetrics.widthPixels * 0.6f).toInt()
        val logoDrawable = splashLogo.drawable
        val splashLogoH = if (logoDrawable != null && logoDrawable.intrinsicWidth > 0) {
            splashLogoW * logoDrawable.intrinsicHeight / logoDrawable.intrinsicWidth
        } else {
            (splashLogoW * 0.25f).toInt()
        }
        splashProgress = SplashProgressView(
            this,
            BitmapFactory.decodeResource(resources, R.drawable.cursor_wand),
            density,
            HOT_X,
            HOT_Y
        ).apply { alpha = 0f }
        splashView.addView(
            splashProgress,
            FrameLayout.LayoutParams(
                splashLogoW,
                (88 * density).toInt(),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = resources.displayMetrics.heightPixels / 2 + splashLogoH / 2 + (20 * density).toInt()
            }
        )

        root.addView(
            splashView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        root.post {
            cursorX = root.width / 2f
            cursorY = root.height / 2f
            updateCursor()
        }

        // 1. The splash logo comes first (no loading bar yet). 2. We check whether the person is signed
        // in. 3. Signed in: the bar appears under the logo and the splash finishes onto the main page.
        // 4. Signed out: the guide takes over with the logo in the same place.
        startSplash()
        authPending = true
        handler.postDelayed(authTimeoutRunnable, 10000L)

        // App page shell: what was learned on earlier runs, plus the two values only the app knows.
        shellLogo = getResourceBase64(R.drawable.header_logo)
        shellViewport = (resources.displayMetrics.widthPixels / (LAYOUT_WIDTH * density)).let {
            "width=$LAYOUT_WIDTH, initial-scale=$it, minimum-scale=$it, maximum-scale=$it, user-scalable=no"
        }
        loadShellPrefs()

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            // As a desktop browser does (2.68.10): an https page may still show http pictures, but not run http scripts.
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // The app's own bundled pages (file:///android_asset/...) don't need this; nothing else on the TV should be readable.
            allowFileAccess = false
            // Present as Desktop Chrome so the site serves its 1440px desktop grid layout.
            userAgentString = DESKTOP_USER_AGENT
        }

        // Start pages already laid out at LAYOUT_WIDTH, scaled to fit the screen.
        webView.setInitialScale(
            (resources.displayMetrics.widthPixels * 100f / (LAYOUT_WIDTH * density) + 0.5f).toInt()
        )

        val initLang = getSavedLanguage()
        appJa = initLang == "ja"
        metrics.appLanguage = if (initLang == "ja") "ja" else "en"
        val initGoogtrans = if (initLang == "ja") "/ja/ja" else "/ja/en"
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
            setCookie("https://www.stardom-world.com", "googtrans=" + initGoogtrans + "; Path=/")
            setCookie("https://www.stardom-world.com", "googtrans=" + initGoogtrans + "; Domain=.stardom-world.com; Path=/")
            flush()
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                sideMenuOpen = false
                indexPanelOpen = false
                showScopeCard("")
                if (isPpvHost(url)) ppvSession = true else if (isSiteHost(url)) ppvSession = false
                pageOnSite = isSiteHost(url)
                updatePpvBar(url)
                watchForRead(view, url)
                if (url != null && url != lastNavigatedUrl) {
                    lastNavigatedUrl = url
                    navSeq++
                    // A page the app draws itself covers the screen as soon as it starts: no transition screen (2.70.0).
                    if (!isAppDrawnUrl(url)) showPageTransitionOverlay()
                }
                url?.let {
                    val path = android.net.Uri.parse(it).path ?: ""
                    if (!path.contains("/contents/") && (path.contains("/set/") || path.contains("/box-contents-index/") || path.contains("/series/") || path.contains("/contents-set/"))) {
                        view.evaluateJavascript("document.documentElement.style.opacity = '0';", null)
                    }
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                val scheme = url.scheme ?: return true
                // Always use https for the Stardom site.
                if (scheme == "http" && (url.host ?: "").endsWith("stardom-world.com")) {
                    view.loadUrl(url.toString().replaceFirst("http://", "https://"))
                    return true
                }
                // Keep web pages inside the app; ignore anything else (intent://, market://, ...).
                return !(scheme == "http" || scheme == "https" || scheme == "file")
            }

            // Every address change, full page loads and in-page ones alike: one page view each (Metrics.kt).
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (!isReload) metrics.page(url)
                // The new page is about to replace the old one on screen. For an app-drawn page that would be the site's
                // own page for a moment: hold the plain cover over it (once per page; later address changes inside the
                // same page, such as a tab change, don't bring it back).
                if (isAppDrawnUrl(url) && appCoverSeq != navSeq) {
                    appCoverSeq = navSeq
                    showAppCover()
                }
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                if (injectedGen != loadGen) injectPageScripts(view)   // 3.6.11: not again when watchForRead already did
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript("document.documentElement.style.opacity = '1';", null)
                // The scripts already went in when the page first showed (onPageCommitVisible), and each one guards
                // against running twice, so sending them all again only made the TV read about 1 MB of script a second
                // time (2.73.0). Ask the page first; inject only if it doesn't have them (the first-show event can be
                // skipped, for instance on a page served from cache or a load that replaced another).
                view.evaluateJavascript("window.__tvInjectedAll === true") { had ->
                    if (had != "true" && !rendererDead) { view.evaluateJavascript("window.__tvInjBy='load'", null); injectPageScripts(view) }
                }
                CookieManager.getInstance().flush()
                // A shell page has no site header for the sign-in check to read. If the app starts on one (after a
                // page-process recovery), carry on as signed in: that is where the person was a moment ago.
                if (authPending && isShellUrl(url)) onAuthReported(false, "/mypage")
                onPageReady()
            }

            // App page shell (2.71.0): the app answers these addresses itself, so the site's My page is never asked for.
            // Runs off the main thread; reads only @Volatile values. Anything unexpected falls back to the real page.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): android.webkit.WebResourceResponse? {
                // 3.5.0: lighter site requests (trackers left out, the home page's 8000 px banners at TV size)
                if (!request.isForMainFrame) {
                    return try {
                        val host = (request.url.host ?: "").lowercase()
                        val path = request.url.path ?: ""
                        if (path.startsWith("/__tvpic/") && hostIs(host, "stardom-world.com")) picResponse(path)   // 3.6.4: the app's own pictures
                        else if (interceptPagePath.startsWith("ppv:")) null   // not a Stardom World page (PPV, payment, outside links): untouched
                        else if (blockedRequest(host, path)) emptyResponse()
                        else if (request.method == "GET" && isBannerImage(host, path)) bannerResponse(request.url.toString(), request.requestHeaders["User-Agent"])
                        else null
                    } catch (_: Throwable) { null }
                }
                interceptPagePath = try {
                    val u = request.url.toString()
                    if (!isSiteHost(u)) "ppv:" + (request.url.host ?: "") else (request.url.path ?: "")
                } catch (_: Throwable) { "" }
                return try {
                    if (request.method != "GET" || !isShellUrl(request.url.toString())) return null
                    val html = shellHtml() ?: return null
                    android.webkit.WebResourceResponse(
                        "text/html", "utf-8", 200, "OK",
                        mapOf("Cache-Control" to "no-store"),
                        java.io.ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
                    )
                } catch (_: Exception) { null }
            }

            // Android ended the page's process (usually the TV ran low on memory) or it crashed. Unhandled, that closes
            // the whole app; handled, the app rebuilds itself and reopens the page it was on.
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                recoverFromRendererGone(detail.didCrash())
                return true
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // A certificate problem is never waved through on a real TV (2.68.10): the connection carries the account's
                // sign-in. Only the Android Studio emulator, which can lack up-to-date certificates, still proceeds, and
                // never on the PPV site (sign-in and payment).
                if (isEmulator() && !isPpvFlow(error.url)) handler.proceed() else handler.cancel()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
                handler.post {
                    if (isPpvFlow(request.origin?.toString())) {
                        // The PPV site only gets protected-media (DRM) playback, nothing like camera or microphone.
                        val ok = request.resources.filter { it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
                        if (ok.isNotEmpty()) request.grant(ok) else request.deny()
                    } else {
                        // Same rule everywhere (2.68.10): protected video playback only, never camera, microphone or the like.
                        val ok = request.resources.filter { it == android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
                        if (ok.isNotEmpty()) request.grant(ok) else request.deny()
                    }
                }
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                // Start the sign-in check as soon as the page is mostly drawn, not only once every
                // image has finished (slow on Fire TV).
                if (newProgress >= 10 && view != null && (authPending || awaitingLogin)) {
                    view.evaluateJavascript(authJs, null)
                }
                if (newProgress >= 90) {
                    onPageReady()
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                fsEnteredAt = SystemClock.uptimeMillis()
                fsStallAction = 0
                handler.removeCallbacks(fsStallCheck)
                // The stall watchdog reads the Stardom player's play state; Stagecrowd pages have none, so it would
                // mistake a playing show for a stuck one and leave full screen after 25 seconds.
                if (!isPpvFlow(webView.url)) handler.postDelayed(fsStallCheck, 10000)
                // Fire TV: GONE collapses the page to 0x0, which shrinks the video layout; keep its size.
                webView.visibility = if (isFireTv()) View.INVISIBLE else View.GONE
                view.alpha = 0f
                root.addView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                view.animate()
                    .alpha(1f)
                    .setDuration(800)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start()
                refreshCursorVisibility()
                webView.evaluateJavascript("window.__tvFs=true;", null)   // the page's layout timers rest (2.74.0)
                scheduleFullScreenResizeNudges()
                updateScopeCard()
                if (ccMode == 1 || ccMode == 2) ccStart()
                // Entered through the player's own full-screen button: start the 8 second countdown and
                // take keyboard focus off the player, otherwise its controls never fade.
                fullScreenInteraction()
                handler.postDelayed({ releasePlayerFocus() }, 500)
                if (isFireTv()) {
                    handler.postDelayed({ fixFireTvCustomView(view) }, 300)
                    handler.postDelayed({ fixFireTvCustomView(view) }, 1500)
                }
            }

            override fun onHideCustomView() {
                hideCustomView()
            }
        }

        startPlayerDebug()
        // After a page-process recovery: back to the page that was open (a Stardom World page only), else the home page.
        val resume = resumeUrl
        resumeUrl = null
        // Timers are paused while the app is out of sight (onStop); make sure a fresh start never inherits that.
        webView.resumeTimers()
        webView.loadUrl(resume ?: START_URL)
    }

    private var rendererDead = false

    // ---- App page shell (2.71.0) -----------------------------------------------------------------------------------
    // Tag Teams, team pages, wrestler pages, Top Rated, championship pages and StarScope are drawn entirely by the app,
    // but each sat on the site's My page (/mypage?tv...=), which was downloaded every time and showed for a moment.
    // For those addresses the app now hands the browser an empty page of its own. The address is unchanged, so the
    // sign-in, saved data and Back all work as before, and the site is not asked for anything.
    // The shell carries the site's own style sheets and its own page translator, learned from real site pages
    // (assets/shelllearn.js). Until those are known (first launch), the real page is used as before.
    @Volatile private var shellCss: List<String> = emptyList()
    @Volatile private var shellTrSrc = ""
    @Volatile private var shellTrInit = ""
    @Volatile private var shellLogo = ""
    @Volatile private var shellViewport = ""

    private fun loadShellPrefs() {
        try {
            val o = org.json.JSONObject(getSharedPreferences("shell", MODE_PRIVATE).getString("site", "") ?: "")
            applyShellInfo(o)
        } catch (_: Exception) {}
    }

    // Keeps only what is safe to write into a page: https style sheet addresses, the translator's https address, and
    // the translator's start-up lines when they can sit inside a script tag unchanged.
    private fun applyShellInfo(o: org.json.JSONObject): Boolean {
        val css = ArrayList<String>()
        val arr = o.optJSONArray("css") ?: return false
        for (i in 0 until minOf(arr.length(), 12)) {
            val h = arr.optString(i)
            if (h.startsWith("https://") && h.length < 600 && !h.contains('"') && !h.contains('<') && !h.contains('>')) css.add(h)
        }
        if (css.isEmpty()) return false
        var src = o.optString("trSrc")
        var init = o.optString("trInit")
        if (!src.startsWith("https://") || src.length > 600 || src.contains('"') || src.contains('<') || src.contains('>')) src = ""
        if (init.length > 4000 || init.contains("</script", ignoreCase = true) || init.contains("<!--")) init = ""
        if (src.isEmpty() || init.isEmpty()) { src = ""; init = "" }
        shellCss = css
        shellTrSrc = src
        shellTrInit = init
        return true
    }

    private fun isShellUrl(url: String?): Boolean {
        if (!SHELL_ON || url == null || !isSiteHost(url)) return false
        val u = try { android.net.Uri.parse(url) } catch (_: Exception) { return false }
        // 2.127.0: a faction page in your build (every unit match is in the index) is drawn on the empty page too,
        // not on top of a site search the page never uses. 2.130.0: the Eras page (all of it comes from eras.json).
        if (u.path == "/contents/search") {
            val q0 = u.encodedQuery ?: return false
            // 2.132.0: every build where StarScope is on (yours, and public builds once the published file is switched on)
            return scopeReadOn() && Regex("(^|&)tv(faction|era)=").containsMatchIn(q0)   // 2.130.0: the Eras page too
        }
        if (u.path != "/mypage") return false
        val q = u.encodedQuery ?: return false
        if (Regex("(^|&)tv(b|real)=").containsMatchIn(q)) return false
        if (Regex("(^|&)tv(teams|team|top|wr|ch|scope)=").containsMatchIn(q)) return true
        // 3.2.0: Ask StarScope (your build): drawn by assets/askscope.js on the empty page.
        if (askOn() && Regex("(^|&)tvask=").containsMatchIn(q)) return true
        // My Favorites and Recently Watched (2.72.0): only builds with the private sheet, where the viewing history
        // comes from the sheet. Public builds read it from the site's My page, so they keep the real page.
        val sheet = BuildConfig.VIDEO_INDEX_URL.isNotEmpty() && BuildConfig.VIDEO_INDEX_KEY.isNotEmpty()
        return sheet && Regex("(^|&)tv(fav|recent)=").containsMatchIn(q)
    }

    // ---- Lighter site requests (3.5.0) --------------------------------------------------------------------------------
    // Runs on the browser's own request threads (shouldInterceptRequest), never the main thread. Anything unexpected
    // answers null, so the browser loads the address itself as before.

    // The page address now loading (main frame), as the request threads see it.
    @Volatile private var interceptPagePath = ""

    // The site's trackers and ads (session recording, tag manager, analytics, ad tags). None of them draws anything, and
    // Clarity in particular records every change to the page, the app's own included. Answered with an empty script.
    private val BLOCKED_HOSTS = listOf(
        "clarity.ms", "googletagmanager.com", "google-analytics.com", "googlesyndication.com",
        "doubleclick.net", "googleadservices.com"
    )
    private fun hostIs(host: String, base: String): Boolean = host == base || host.endsWith(".$base")
    private fun blockedRequest(host: String, path: String): Boolean {
        if (BLOCKED_HOSTS.any { hostIs(host, it) }) return true
        // reCAPTCHA (about 350 KB of script) only on the home page, which has no form that needs it. Sign-in, sign-up
        // and every other page keep it.
        val p = interceptPagePath
        if ((p == "/" || p == "/index.html" || p.isEmpty()) &&
            ((hostIs(host, "google.com") && path.startsWith("/recaptcha/")) || (hostIs(host, "gstatic.com") && path.startsWith("/recaptcha/")))) return true
        return false
    }
    private fun emptyResponse(): android.webkit.WebResourceResponse =
        android.webkit.WebResourceResponse(
            "application/javascript", "utf-8", 200, "OK",
            mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*"),
            java.io.ByteArrayInputStream(ByteArray(0))
        )

    // The home page's banners (/file_upload/images/…) are 8000 x 2549 pictures, a 22 MB PNG and a 5 MB JPEG, about 78 MB
    // each once drawn; the app's hero shows them about 1300 px wide and changes slide every 5 s. The app fetches each
    // banner once, keeps a copy at most 2000 px wide (a quarter, a half or as it is) in its cache, and hands the page that.
    // Same picture and shape, so nothing on the page moves. Rechecked with the site (If-None-Match) after 12 hours.
    private val HERO_MAX_W = 2000
    private val HERO_RECHECK_MS = 12L * 3600 * 1000
    private val heroLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun isBannerImage(host: String, path: String): Boolean {
        if (!hostIs(host, "stardom-world.com") || !path.startsWith("/file_upload/images/")) return false
        val p = path.lowercase()
        return p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg")
    }
    private fun heroKey(url: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }
    private fun bannerResponse(url: String, ua: String?): android.webkit.WebResourceResponse? {
        val dir = java.io.File(cacheDir, "banners").apply { mkdirs() }
        val key = heroKey(url)
        val lock = heroLocks.getOrPut(key) { Any() }
        synchronized(lock) {
            val out = java.io.File(dir, "$key.img")
            val meta = java.io.File(dir, "$key.meta")   // line 1: mime type, line 2: the site's ETag
            val m = if (meta.exists()) meta.readLines() else emptyList()
            val have = out.exists() && out.length() > 0 && m.isNotEmpty()
            if (have && System.currentTimeMillis() - out.lastModified() < HERO_RECHECK_MS) return serveFile(out, m[0])
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10000; readTimeout = 20000
                if (!ua.isNullOrEmpty()) setRequestProperty("User-Agent", ua)
                if (have && m.size > 1 && m[1].isNotEmpty()) setRequestProperty("If-None-Match", m[1])
            }
            try {
                val code = conn.responseCode
                if (code == 304 && have) { out.setLastModified(System.currentTimeMillis()); return serveFile(out, m[0]) }
                if (code != 200) return if (have) serveFile(out, m[0]) else null
                val etag = conn.getHeaderField("ETag") ?: ""
                val raw = java.io.File(dir, "$key.raw")
                conn.inputStream.use { inp -> raw.outputStream().use { inp.copyTo(it, 65536) } }
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(raw.path, b)
                if (b.outWidth <= 0) { raw.delete(); return null }
                var mime = if (b.outMimeType == "image/png") "image/png" else "image/jpeg"
                if (b.outWidth <= HERO_MAX_W) {
                    if (!raw.renameTo(out)) { raw.copyTo(out, true); raw.delete() }
                } else {
                    var sample = 1
                    while (b.outWidth / (sample * 2) >= HERO_MAX_W) sample *= 2
                    if (b.outWidth / sample > HERO_MAX_W * 3 / 2) sample *= 2   // e.g. 3500 px: halve to 1750 rather than keep it
                    val bmp = BitmapFactory.decodeFile(raw.path, BitmapFactory.Options().apply { inSampleSize = sample })
                    raw.delete()
                    if (bmp == null) return null
                    val tmp = java.io.File(dir, "$key.tmp")
                    // A picture with see-through parts stays a PNG; any other becomes a JPEG.
                    val png = bmp.hasAlpha()
                    mime = if (png) "image/png" else "image/jpeg"
                    tmp.outputStream().use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, it) }
                    bmp.recycle()
                    if (!tmp.renameTo(out)) { tmp.copyTo(out, true); tmp.delete() }
                }
                meta.writeText(mime + "\n" + etag)
                return serveFile(out, mime)
            } finally {
                conn.disconnect()
            }
        }
    }
    // 3.6.4: the app's own pictures (wrestler photos and cut-outs, faction logos, show posters, the star sky) by address.
    // They used to go to the page as text (a data address): a cut-out is about 440 KB, sent through the bridge, copied
    // into the page's HTML and decoded while the page's script waited (My Favorites: about 4.2 s for its cards). Now the
    // bridge answers a short address at once and the picture loads like any other. Only these files are served:
    //   /__tvpic/r/<res name>  (wspot_, wrestler_, wcut_, faction_logo_), /__tvpic/f/poster_<m>.jpg (downloaded),
    //   /__tvpic/a/posters/<m>.jpg and /__tvpic/a/spot_stars.jpg (in the app).
    private fun picRes(resId: Int): String = "/__tvpic/r/" + resources.getResourceEntryName(resId) + "?v=" + BuildConfig.VERSION_CODE
    private val assetSeen = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private fun assetExists(name: String): Boolean = assetSeen.getOrPut(name) {
        try { assets.open(name).close(); true } catch (_: Exception) { false }
    }
    private val PIC_RES = Regex("^(wspot|wrestler|wcut|faction_logo)_[a-z0-9_]+$")
    private val PIC_FILE = Regex("^poster_[A-Za-z0-9_-]+\\.jpg$")
    private val PIC_ASSET = Regex("^(posters/[A-Za-z0-9_-]+\\.jpg|spot_stars\\.jpg)$")
    private fun picResponse(path: String): android.webkit.WebResourceResponse {
        val none = android.webkit.WebResourceResponse("image/png", null, 404, "Not Found", mapOf("Cache-Control" to "no-store"), java.io.ByteArrayInputStream(ByteArray(0)))
        return try {
            val rest = path.removePrefix("/__tvpic/")
            val raw: java.io.InputStream = when {
                rest.startsWith("r/") -> {
                    val n = rest.substring(2)
                    if (!PIC_RES.matches(n)) return none
                    val id = resources.getIdentifier(n, "drawable", packageName)
                    if (id == 0) return none
                    resources.openRawResource(id)
                }
                rest.startsWith("f/") -> {
                    val n = rest.substring(2)
                    if (!PIC_FILE.matches(n)) return none
                    val f = java.io.File(filesDir, n)
                    if (!f.exists()) return none
                    java.io.FileInputStream(f)
                }
                rest.startsWith("a/") -> {
                    val n = rest.substring(2)
                    if (!PIC_ASSET.matches(n)) return none
                    assets.open(n)
                }
                else -> return none
            }
            // PNG or JPEG, from the first byte
            val inp = java.io.BufferedInputStream(raw, 16384)
            inp.mark(4)
            val b0 = inp.read()
            inp.reset()
            android.webkit.WebResourceResponse(
                if (b0 == 0x89) "image/png" else "image/jpeg", null, 200, "OK",
                mapOf("Cache-Control" to "max-age=86400"), inp
            )
        } catch (_: Throwable) { none }
    }
    private fun serveFile(f: java.io.File, mime: String): android.webkit.WebResourceResponse =
        android.webkit.WebResourceResponse(
            mime, null, 200, "OK",
            mapOf("Cache-Control" to "max-age=43200"),
            java.io.FileInputStream(f)
        )

    private fun htmlAttr(v: String): String = v.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")

    // The empty page. Japanese as its language, like the site's pages, so the translator treats it the same way.
    private fun shellHtml(): String? {
        val css = shellCss
        if (css.isEmpty()) return null
        val sb = StringBuilder(4096)
        sb.append("<!DOCTYPE html><html lang=\"ja\"><head><meta charset=\"utf-8\"><title>Stardom World</title>")
        if (shellViewport.isNotEmpty()) sb.append("<meta name=\"viewport\" content=\"").append(htmlAttr(shellViewport)).append("\">")
        sb.append("<style>html,body{margin:0;background:#0B1118;color:#fff;}</style>")
        for (h in css) sb.append("<link rel=\"stylesheet\" href=\"").append(htmlAttr(h)).append("\">")
        sb.append("<style>html,body{background:#0B1118 !important;}</style>")
        sb.append("<script>window.__tvShell=true;</script></head><body data-tv-shell=\"1\">")
        // The header logo, where the menu looks for it (hidden; the menu draws its own copy).
        if (shellLogo.isNotEmpty()) sb.append("<div style=\"display:none\"><h1><a href=\"/\"><img alt=\"\" src=\"").append(shellLogo).append("\"></a></h1></div>")
        if (SHELL_TRANSLATE && shellTrSrc.isNotEmpty() && shellTrInit.isNotEmpty()) {
            sb.append("<div id=\"google_translate_element\"></div><script>").append(shellTrInit).append("</script>")
            sb.append("<script src=\"").append(htmlAttr(shellTrSrc)).append("\"></script>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    // Whether the page now showing is a Stardom World page. The app's bridge (AndroidHost) is visible to whatever page
    // is open, so the calls that reach the private sheet check this first (2.68.10) and answer nothing anywhere else
    // (Stagecrowd, or any outside page a link leads to). Read from the bridge's own thread, hence @Volatile.
    @Volatile private var pageOnSite = false

    // ---- StarScope switches (2.76.0) ---------------------------------------------------------------------------------
    // One private switch used to cover everything StarScope. It is now three:
    //   scopeReadOn()  reading StarScope (cards, Shows, the player's fight card and Skip Entrances, the Wrestlers menu's
    //                  Current | Past | Guests): your build from the sheet; every other build from the published
    //                  StarScope file, and only once that file says "public": true.
    //   scopeLogOn()   logging (the logger panel, the video log, the phone link): your build only, for now.
    //   sheetOn()      private sync with the sheet (favorites, team lists, Recently Watched): your build only, always.
    private fun sheetOn(): Boolean = BuildConfig.VIDEO_INDEX_URL.isNotEmpty() && BuildConfig.VIDEO_INDEX_KEY.isNotEmpty()
    private fun scopeLogOn(): Boolean = BuildConfig.VIDEO_INDEX_DRYRUN && sheetOn()
    private fun scopeReadOn(): Boolean = sheetOn() || scopeFilePublic()
    // 3.2.0: Ask StarScope, your build only (it asks Gemini through the sheet's script, where the key is kept).
    private fun askOn(): Boolean = scopeLogOn()

    private val scopeListLock = Any()   // 2.121.3: the StarScope list file (scopeListLoad / scopeListSave)

    // ---- Background activity (2.124.0, assets/bgstatus.js): what the app is fetching or saving out of sight, for the
    // small status pill in the top right. Running tasks are kept here (not in the page), so a task started on one page
    // still shows after moving to the next. Each change is pushed to the page; a page that opens reads it once.
    private val bgLock = Any()
    private val bgTasks = LinkedHashMap<String, org.json.JSONObject>()
    private var bgLast: org.json.JSONObject? = null   // the last finished task worth showing: en, ja, ok, at, changed
    private fun bgBegin(id: String, en: String, ja: String) {
        synchronized(bgLock) { bgTasks[id] = org.json.JSONObject().put("en", en).put("ja", ja).put("t", System.currentTimeMillis()) }
        bgPush()
    }
    // en == null: finish quietly (nothing to report), unless it failed.
    private fun bgEnd(id: String, ok: Boolean, en: String?, ja: String?, changed: Boolean) {
        synchronized(bgLock) {
            val t = bgTasks.remove(id)
            if (en != null) bgLast = org.json.JSONObject().put("en", en).put("ja", ja ?: en).put("ok", ok).put("at", System.currentTimeMillis()).put("changed", changed).put("shown", 0L)
            else if (!ok && t != null) bgLast = org.json.JSONObject().put("en", t.optString("en") + ": failed").put("ja", t.optString("ja") + "：失敗").put("ok", false).put("at", System.currentTimeMillis()).put("changed", false).put("shown", 0L)
        }
        bgPush()
    }
    private fun bgJson(): String = synchronized(bgLock) {
        val now = System.currentTimeMillis()
        bgTasks.entries.removeAll { now - it.value.optLong("t") > 120_000L }   // a reply that never came back (page left mid-request)
        val run = org.json.JSONArray(); bgTasks.values.forEach { run.put(it) }
        org.json.JSONObject().put("run", run).put("last", bgLast ?: org.json.JSONObject.NULL).put("now", now).put("covered", bgCovered()).toString()
    }
    // 2.124.3: the page can't be seen yet (launch splash, the transition screen, or the cover over an app-drawn page), so a
    // finished message waits instead of running out behind it.
    private fun bgCovered(): Boolean = try {
        !splashDone || transitionShowing || appCover?.visibility == View.VISIBLE || (::splashView.isInitialized && splashView.parent != null)
    } catch (_: Exception) { false }
    private fun bgPush() {
        if (!::webView.isInitialized) return
        val js = "window.__tvBgSet && window.__tvBgSet(" + org.json.JSONObject.quote(bgJson()) + ")"
        runOnUiThread { try { webView.evaluateJavascript(js, null) } catch (_: Exception) {} }
    }
    // What a sheet request is, for the pill: [English, Japanese], or null for quick reads that stay silent.
    private fun bgLabel(action: String, body: org.json.JSONObject): Array<String>? = when (action) {
        "vi_cards" -> if (body.has("since")) arrayOf("Checking StarScope for changes", "StarScopeの更新を確認中") else arrayOf("Downloading the full StarScope list", "StarScopeリストを全件ダウンロード中")
        "vi_save" -> arrayOf("Saving match", "試合を保存中")
        "vi_propose" -> arrayOf("Saving new name", "新しい名前を保存中")
        "vi_thumbs" -> arrayOf("Saving thumbnails", "サムネイルを保存中")
        "vi_show_venue" -> arrayOf("Saving venue", "会場を保存中")
        "fav_put", "fav_replace" -> arrayOf("Saving favorites", "お気に入りを保存中")
        "tm_put" -> arrayOf("Saving team matches", "タッグ試合を保存中")
        else -> null
    }

    private fun scopeCompleteYears(): String {
        if (!scopeReadOn()) return "[]"   // 2.132.0: public builds too, once the published StarScope file is switched on
        // 2.106.0: 2025 fully logged; 2.109.0: 2024 too. 2.121.2: the last list read from the roster file is kept, so a
        // missing or unreadable roster file no longer drops the earlier complete years.
        val prefs = getSharedPreferences("roster", MODE_PRIVATE)
        val got = rosterData()?.optJSONObject("starscope")?.optJSONArray("completeYears")?.toString()
        if (got != null) { if (prefs.getString("scopeYears", "") != got) prefs.edit().putString("scopeYears", got).apply(); return got }
        return prefs.getString("scopeYears", null) ?: "[2018,2019,2020,2021,2022,2023,2024,2025,2026]"
    }

    // The published StarScope file (docs/STARSCOPE_PUBLIC.md), kept on the TV as starscope.json.
    // 2.132.0: it is about 9 MB, so it is no longer held in memory or handed to a page whole. Once per download it is split
    // into what pages read: the card list (scope_list.json, the same file your build's pages keep, read with scopeListLoad)
    // and the roster (scope_roster.json); whether it is switched on for public builds is kept as a setting.
    // 3.1.0: the compact StarScope list (assets/scopestore.js unpacks it). Same cards, with
    //  - each wrestler's search keys ("p") kept once in a shared table (A) and referred to by number (negative: flagged)
    //  - the site's thumbnail address prefix (TP) left off ("~" + the rest)
    //  - the empty values most cards share (D for the card, XD for its "x" block) left out, put back when unpacked.
    // The page unpacks it to exactly the cards the full list has. Keep in step with compact() in assets/scopestore.js.
    private val SCOPE_COMPACT = "scope_list_c.json"
    private val SCOPE_TP = "https://www.stardom-world.com/storage/generated/images/thumbnail/960x540/content-"
    private fun scopeDefaults(): org.json.JSONObject = org.json.JSONObject()
        .put("sr", "").put("she", "").put("bl", "").put("ed", "").put("ss", org.json.JSONObject.NULL)
        .put("vt", "").put("vtj", "").put("tn", org.json.JSONObject.NULL).put("tnj", org.json.JSONObject.NULL)
    private fun scopeXDefaults(): org.json.JSONObject = org.json.JSONObject()
        .put("sg", "").put("sgj", "").put("c", "").put("r", 0).put("rc", 0).put("dk", false).put("cv", "").put("bk", "")
    private fun sameJsonValue(a: Any?, b: Any?): Boolean {
        val an = a == null || a == org.json.JSONObject.NULL; val bn = b == null || b == org.json.JSONObject.NULL
        if (an || bn) return an && bn
        if (a is Boolean || b is Boolean) return a == b
        if (a is Number && b is Number) return a.toDouble() == b.toDouble()
        if (a is String && b is String) return a == b
        return false
    }
    private fun scopeCompact(cards: org.json.JSONObject, t: Long, at: String): String {
        val d = scopeDefaults(); val xd = scopeXDefaults()
        val aliasIdx = HashMap<String, Int>(); val aliases = org.json.JSONArray()
        val out = StringBuilder(cards.length() * 700)
        var first = true
        val ids = cards.keys()
        while (ids.hasNext()) {
            val id = ids.next()
            val src = cards.optJSONObject(id) ?: continue
            val v = org.json.JSONObject()
            val ks = src.keys()
            while (ks.hasNext()) {
                val k = ks.next(); val x = src.opt(k)
                if (d.has(k) && sameJsonValue(x, d.opt(k))) continue
                v.put(k, x)
            }
            val xo = src.optJSONObject("x")
            if (xo != null) {
                val x2 = org.json.JSONObject(); val xk = xo.keys()
                while (xk.hasNext()) { val k = xk.next(); val x = xo.opt(k); if (xd.has(k) && sameJsonValue(x, xd.opt(k))) continue; x2.put(k, x) }
                v.put("x", x2)
            }
            val p = src.optJSONArray("p")
            if (p != null) {
                // only when every entry is [keys, true|false]; anything else stays as it is
                var ok = true
                for (i in 0 until p.length()) { val sd = p.optJSONArray(i); if (sd == null) { ok = false; break }
                    for (j in 0 until sd.length()) { val e = sd.optJSONArray(j); if (e == null || e.length() != 2 || e.optJSONArray(0) == null || e.opt(1) !is Boolean) { ok = false; break } }
                    if (!ok) break }
                if (ok) {
                    val p2 = org.json.JSONArray()
                    for (i in 0 until p.length()) {
                        val sd = p.getJSONArray(i); val s2 = org.json.JSONArray()
                        for (j in 0 until sd.length()) {
                            val e = sd.getJSONArray(j); val keyArr = e.getJSONArray(0); val key = keyArr.toString()
                            val n = aliasIdx.getOrPut(key) { aliases.put(keyArr); aliases.length() - 1 }
                            s2.put(if (e.getBoolean(1)) -1 - n else n)
                        }
                        p2.put(s2)
                    }
                    v.put("p", p2)
                }
            }
            val th = src.optString("th", "")
            if (th.startsWith(SCOPE_TP)) v.put("th", "~" + th.substring(SCOPE_TP.length))
            if (!first) out.append(',')
            first = false
            out.append(org.json.JSONObject.quote(id)).append(':').append(v.toString())
        }
        val head = org.json.JSONObject().put("z", 1).put("t", t).put("s", at).put("f", t).put("pub", true)
            .put("D", d).put("XD", xd).put("TP", SCOPE_TP).put("A", aliases)
        val h = head.toString()
        return h.substring(0, h.length - 1) + ",\"map\":{" + out.toString() + "}}"
    }
    private fun writeScopeCompact(json: String) {
        val tmp = java.io.File(filesDir, SCOPE_COMPACT + ".tmp"); val f = java.io.File(filesDir, SCOPE_COMPACT)
        tmp.writeText(json)
        if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
    }
    // 3.4.0: the StarScope cards by video id, from the compact list, kept by the app between pages. A page asks for the
    // cards it needs one at a time (assets/scopestore.js), so most pages never receive or unpack the whole list. Built
    // once per list (on a background thread at start and after each update).
    // 3.6.4: the index keeps only where each card sits in the compact file (byte position and length, packed in a Long:
    // start shl 32 or length), and a card is read from the file when it is asked for. With the positions file kept from
    // the last full build (scope_list_c.idx), the index is ready at app start without reading the 4.6 MB list at all.
    private var scopeIdx: HashMap<String, Long>? = null
    private var scopeIdxHead: String = ""
    private var scopeIdxStamp = 0L
    // 3.6.2: how long the last build took and how many builds so far (page_ready scope_build_ms, through scopeHead)
    private var scopeIdxBuildMs = 0L
    private var scopeIdxBuilds = 0
    // Call with scopeListLock held. False when there is no compact list (or it is older than the full one).
    private fun scopeIndexReady(): Boolean {
        val c = java.io.File(filesDir, SCOPE_COMPACT); val f = java.io.File(filesDir, "scope_list.json")
        if (!c.exists() || (f.exists() && c.lastModified() < f.lastModified())) { scopeIdx = null; scopeIdxHead = ""; return false }
        val stamp = c.lastModified() * 31 + c.length()
        if (scopeIdx != null && scopeIdxStamp == stamp) return true
        scopeIdx = null; scopeIdxHead = ""
        val tb = SystemClock.uptimeMillis()
        var kind = "fast"
        val ok = scopeIndexFromOffsets(c, stamp) || run { kind = "full"; scopeIndexFull(c, stamp) }
        if (!ok) return false
        scopeIdxBuildMs = SystemClock.uptimeMillis() - tb; scopeIdxBuilds++
        // 3.6.4: one scope_index event per build (fast: from the positions file; full: through the whole list)
        try {
            if (::metrics.isInitialized) metrics.scopeIndex(kind, scopeIdxBuildMs, scopeIdx?.size ?: 0,
                SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis())
        } catch (_: Throwable) {}
        return true
    }
    private fun isWsByte(b: Byte): Boolean = b == ' '.code.toByte() || b == '\n'.code.toByte() || b == '\r'.code.toByte() || b == '\t'.code.toByte()
    // The full build: one pass through the compact file's bytes (JSON's braces and quotes are single bytes in UTF-8, and
    // no byte of a longer character can be mistaken for one). Writes the positions file for the next start.
    private fun scopeIndexFull(c: java.io.File, stamp: Long): Boolean {
        val s = c.readBytes()
        val n = s.size
        val pat = "\"map\":{".toByteArray(Charsets.UTF_8)
        var mi = -1
        var j = 0
        while (j <= n - pat.size) {
            var k = 0
            while (k < pat.size && s[j + k] == pat[k]) k++
            if (k == pat.size) { mi = j; break }
            j++
        }
        if (mi < 0) return false
        var he = mi
        while (he > 0 && isWsByte(s[he - 1])) he--
        if (he > 0 && s[he - 1] == ','.code.toByte()) he--
        val Q = '"'.code.toByte(); val BS = '\\'.code.toByte(); val OB = '{'.code.toByte(); val CB = '}'.code.toByte()
        val idx = HashMap<String, Long>(8192)
        val offs = StringBuilder(200000)
        var i = mi + pat.size
        fun skipWs() { while (i < n && isWsByte(s[i])) i++ }
        while (true) {
            skipWs()
            if (i >= n || s[i] == CB) break
            if (s[i] == ','.code.toByte()) { i++; continue }
            if (s[i] != Q) return false
            var ke = i + 1
            while (ke < n && s[ke] != Q) ke++
            if (ke >= n) return false
            val key = String(s, i + 1, ke - i - 1, Charsets.UTF_8)
            i = ke + 1
            skipWs()
            if (i >= n || s[i] != ':'.code.toByte()) return false
            i++
            skipWs()
            if (i >= n || s[i] != OB) return false
            // one card: to its matching brace, minding text in quotes
            val st = i
            var depth = 0; var inStr = false
            while (i < n) {
                val ch = s[i]
                if (inStr) { if (ch == BS) i++ else if (ch == Q) inStr = false }
                else if (ch == Q) inStr = true
                else if (ch == OB) depth++
                else if (ch == CB) { depth--; if (depth == 0) { i++; break } }
                i++
            }
            if (depth != 0) return false
            idx[key] = (st.toLong() shl 32) or (i - st).toLong()
            offs.append(key).append('\t').append(st).append('\t').append(i - st).append('\n')
        }
        if (idx.isEmpty()) return false
        scopeIdx = idx; scopeIdxHead = String(s, 0, he, Charsets.UTF_8) + "}"; scopeIdxStamp = stamp
        writeScopeOffsets(stamp, he, offs)
        return true
    }
    // 3.6.3: the positions file. 3.6.4: version 2, byte positions. Line 1: "v2 <stamp> <header bytes>"; then
    // "<id>\t<start>\t<length>" per card. Only used when its stamp is the compact file's own.
    private val SCOPE_OFFSETS = "scope_list_c.idx"
    private fun writeScopeOffsets(stamp: Long, headLen: Int, offs: StringBuilder) {
        try {
            val tmp = java.io.File(filesDir, "$SCOPE_OFFSETS.tmp"); val f = java.io.File(filesDir, SCOPE_OFFSETS)
            val txt = "v2 " + stamp + " " + headLen + "\n" + offs
            tmp.writeText(txt)
            if (!tmp.renameTo(f)) { f.writeText(txt); tmp.delete() }
        } catch (_: Throwable) {}
    }
    // Call with scopeListLock held. True when the index was built from the positions file (checked against a few
    // cards in the list itself: each must start with { and end with }).
    private fun scopeIndexFromOffsets(c: java.io.File, stamp: Long): Boolean {
        return try {
            val f = java.io.File(filesDir, SCOPE_OFFSETS)
            if (!f.exists()) return false
            val t = f.readText()
            val nl = t.indexOf('\n')
            if (nl < 0) return false
            val h = t.substring(0, nl).split(' ')
            if (h.size != 3 || h[0] != "v2" || h[1].toLongOrNull() != stamp) return false
            val headLen = h[2].toIntOrNull() ?: return false
            val size = c.length()
            if (headLen <= 0 || headLen > size) return false
            val idx = HashMap<String, Long>(8192)
            val order = ArrayList<Long>(8192)
            var p = nl + 1
            val n = t.length
            while (p < n) {
                val e = t.indexOf('\n', p).let { if (it < 0) n else it }
                val a = t.indexOf('\t', p); val b = if (a in p until e) t.indexOf('\t', a + 1) else -1
                if (a < 0 || b < 0 || b >= e) return false
                val st = t.substring(a + 1, b).toLong(); val len = t.substring(b + 1, e).toLong()
                if (st < headLen || len < 2 || st + len > size) return false
                val v = (st shl 32) or len
                idx[t.substring(p, a)] = v; order.add(v)
                p = e + 1
            }
            if (idx.isEmpty()) return false
            java.io.RandomAccessFile(c, "r").use { raf ->
                for (v in listOf(order[0], order[order.size / 2], order[order.size - 1])) if (scopeReadAt(raf, v) == null) return false
                val hb = ByteArray(headLen)
                raf.seek(0); raf.readFully(hb)
                scopeIdxHead = String(hb, Charsets.UTF_8) + "}"
            }
            scopeIdx = idx; scopeIdxStamp = stamp
            true
        } catch (_: Throwable) { false }
    }
    // One card's text from the compact file, or null when what is there isn't a card (then the index is dropped, so the
    // next call does the full build).
    private fun scopeReadAt(raf: java.io.RandomAccessFile, v: Long): String? {
        val st = v ushr 32; val len = (v and 0xffffffffL).toInt()
        val b = ByteArray(len)
        raf.seek(st); raf.readFully(b)
        if (b[0] != '{'.code.toByte() || b[len - 1] != '}'.code.toByte()) return null
        return String(b, Charsets.UTF_8)
    }
    // Call with scopeListLock held, after scopeIndexReady(). The cards asked for that exist, by id.
    private fun scopeCardsRead(ids: List<String>): Map<String, String> {
        val idx = scopeIdx ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        java.io.RandomAccessFile(java.io.File(filesDir, SCOPE_COMPACT), "r").use { raf ->
            for (id in ids) {
                val v = idx[id] ?: continue
                val card = scopeReadAt(raf, v)
                if (card == null) {
                    scopeIdx = null; scopeIdxHead = ""; scopeIdxStamp = 0L
                    java.io.File(filesDir, SCOPE_OFFSETS).delete()
                    return out
                }
                out[id] = card
            }
        }
        return out
    }
    // 3.6.5: which cards have which wrestlers and titles, so a wrestler, tag team or title page asks for just its own
    // cards instead of the whole list (assets/scopestore.js __tvScopeIdsWith). Built from the compact file the first
    // time a page asks, once per list. person: participant number (the header's A list) -> cards; tv: title id -> cards;
    // always: cards whose participants aren't in the compact numbered form (every such card is handed back).
    // 3.6.8: also fa: faction id -> cards whose wrestlers' factions (x.fa) name it; carriers: faction id -> participant
    // numbers of the wrestlers listed with it on some card (the faction page counts them for it on other matches too).
    private class ScopeWho(val stamp: Long, val ids: Array<String>, val person: HashMap<Int, IntArray>,
                           val tv: HashMap<String, IntArray>, val always: IntArray,
                           val fa: HashMap<String, IntArray>, val carriers: HashMap<String, IntArray>)
    private var scopeWho: ScopeWho? = null
    // A small JSON reader for the arrays in a card (p, fa): lists, whole numbers, text, null, true, false.
    private class JsonCur(val s: ByteArray, var i: Int, val end: Int)
    private fun jsonVal(c: JsonCur): Any? {
        val s = c.s
        while (c.i < c.end && (s[c.i] == ' '.code.toByte() || s[c.i] == '\n'.code.toByte() || s[c.i] == '\r'.code.toByte() || s[c.i] == '\t'.code.toByte())) c.i++
        if (c.i >= c.end) throw IllegalStateException("end")
        val b = s[c.i].toInt().toChar()
        when {
            b == '[' -> {
                c.i++
                val out = ArrayList<Any?>()
                while (true) {
                    while (c.i < c.end && (s[c.i] == ' '.code.toByte() || s[c.i] == ','.code.toByte() || s[c.i] == '\n'.code.toByte())) c.i++
                    if (c.i >= c.end) throw IllegalStateException("end")
                    if (s[c.i] == ']'.code.toByte()) { c.i++; return out }
                    out.add(jsonVal(c))
                }
            }
            b == '"' -> {
                val a = c.i + 1; c.i = a
                var esc = false
                while (c.i < c.end && s[c.i] != '"'.code.toByte()) { if (s[c.i] == '\\'.code.toByte()) { esc = true; c.i++ }; c.i++ }
                val raw = String(s, a, c.i - a, Charsets.UTF_8)
                c.i++
                return if (esc) (try { org.json.JSONArray("[\"" + raw + "\"]").getString(0) } catch (_: Exception) { raw }) else raw
            }
            b == 'n' -> { c.i += 4; return null }
            b == 't' -> { c.i += 4; return true }
            b == 'f' -> { c.i += 5; return false }
            b == '-' || b in '0'..'9' -> {
                val a = c.i; c.i++
                while (c.i < c.end && (s[c.i].toInt().toChar().let { it in '0'..'9' || it == '.' || it == 'e' || it == 'E' || it == '+' || it == '-' })) c.i++
                val t = String(s, a, c.i - a, Charsets.US_ASCII)
                return t.toIntOrNull() ?: t.toDoubleOrNull()
            }
            b == '{' -> {   // not expected inside p or fa: skip it whole
                var depth = 0; var inStr = false
                while (c.i < c.end) {
                    val ch = s[c.i]
                    if (inStr) { if (ch == '\\'.code.toByte()) c.i++ else if (ch == '"'.code.toByte()) inStr = false }
                    else if (ch == '"'.code.toByte()) inStr = true
                    else if (ch == '{'.code.toByte()) depth++
                    else if (ch == '}'.code.toByte()) { depth--; if (depth == 0) { c.i++; return emptyMap<String, Any?>() } }
                    c.i++
                }
                throw IllegalStateException("end")
            }
            else -> throw IllegalStateException("bad")
        }
    }
    private fun bytesAt(s: ByteArray, at: Int, end: Int, pat: ByteArray): Boolean {
        if (at + pat.size > end) return false
        for (k in pat.indices) if (s[at + k] != pat[k]) return false
        return true
    }
    // Call with scopeListLock held, after scopeIndexReady().
    private fun scopeWhoReady(): ScopeWho? {
        val idx = scopeIdx ?: return null
        scopeWho?.let { if (it.stamp == scopeIdxStamp) return it }
        val w = scopeWhoBuild(idx, scopeIdxStamp) ?: return null
        scopeWho = w
        return w
    }
    // 3.6.9: built by the index's own thread right after the index (scopeIndexWarm), without holding the list's lock, so
    // the first wrestler, team, title or faction page after a start no longer waits for it (3.7 s in 3.6.8).
    // 3.6.10: and it waits until the first page says it is ready, or 10 s after the start, so it no longer competes
    // with the first home page (whose menu and styles got slower in 3.6.9). A page that needs it sooner starts it at once.
    @Volatile private var scopeWhoBuilding = false
    private val scopeWhoGo = java.util.concurrent.CountDownLatch(1)
    @Volatile private var scopeWhoAsked = false
    private val scopeStartedAt = SystemClock.uptimeMillis()
    private fun scopeWhoWait() {
        if (scopeWhoBuilding) { scopeWhoAsked = true; scopeWhoGo.countDown() }
        val t0 = SystemClock.uptimeMillis()
        while (scopeWhoBuilding && SystemClock.uptimeMillis() - t0 < 5000) Thread.sleep(20)
    }
    private fun scopeWhoBuild(idx: HashMap<String, Long>, stamp: Long): ScopeWho? {
        val cf = java.io.File(filesDir, SCOPE_COMPACT)
        if (cf.lastModified() * 31 + cf.length() != stamp) return null
        val s = cf.readBytes()
        if (cf.lastModified() * 31 + s.size.toLong() != stamp) return null   // replaced while it was read
        val P = "\"p\":[".toByteArray(Charsets.UTF_8); val TV = "\"tv\":[".toByteArray(Charsets.UTF_8); val FA = "\"fa\":[".toByteArray(Charsets.UTF_8)
        val Q = '"'.code.toByte(); val BS = '\\'.code.toByte()
        val ids = ArrayList<String>(idx.size)
        val person = HashMap<Int, ArrayList<Int>>(4096); val tv = HashMap<String, ArrayList<Int>>(64); val always = ArrayList<Int>()
        val fa = HashMap<String, ArrayList<Int>>(64); val carriers = HashMap<String, HashSet<Int>>(64)
        fun dec(x: Any?): Int? = (x as? Int)?.let { if (it < 0) -1 - it else it }   // -1-n stands for n (the winning side's mark)
        for ((id, v) in idx) {
            val ord = ids.size; ids.add(id)
            val st = (v ushr 32).toInt(); val end = st + (v and 0xffffffffL).toInt()
            if (end > s.size) return null
            var i = st
            var odd = false
            var sides: List<*>? = null; var fas: List<*>? = null
            val cardTv = ArrayList<String>()
            try {
                while (i < end) {
                    if (s[i] == Q && bytesAt(s, i, end, P)) {
                        val c = JsonCur(s, i + P.size - 1, end); val got = jsonVal(c) as? List<*>; i = c.i
                        if (got == null) odd = true else if (sides == null) sides = got
                    } else if (s[i] == Q && bytesAt(s, i, end, FA)) {
                        val c = JsonCur(s, i + FA.size - 1, end); val got = jsonVal(c) as? List<*>; i = c.i
                        if (got != null && fas == null) fas = got
                    } else if (s[i] == Q && bytesAt(s, i, end, TV)) {
                        val c = JsonCur(s, i + TV.size - 1, end); val got = jsonVal(c) as? List<*>; i = c.i
                        got?.forEach { if (it is String) cardTv.add(it) }
                    } else if (s[i] == Q) {
                        // any other text: skip it whole, so nothing inside it is mistaken for a key
                        i++; while (i < end && s[i] != Q) { if (s[i] == BS) i++; i++ }; i++
                    } else i++
                }
            } catch (_: Exception) { odd = true }
            val seen = HashSet<Int>()
            sides?.forEach { sd -> (sd as? List<*>)?.forEach { e -> val n = dec(e); if (n != null) seen.add(n) else odd = true } ?: run { odd = true } }
            for (n in seen) person.getOrPut(n) { ArrayList() }.add(ord)
            for (t in cardTv) tv.getOrPut(t) { ArrayList() }.add(ord)
            if (odd) always.add(ord)
            fas?.forEachIndexed { si, fsd ->
                val sd = sides?.getOrNull(si) as? List<*>
                (fsd as? List<*>)?.forEachIndexed { j, f ->
                    if (f is String && f.isNotEmpty()) {
                        val l = fa.getOrPut(f) { ArrayList() }; if (l.isEmpty() || l[l.size - 1] != ord) l.add(ord)
                        dec(sd?.getOrNull(j))?.let { carriers.getOrPut(f) { HashSet() }.add(it) }
                    }
                }
            }
        }
        return ScopeWho(stamp, ids.toTypedArray(),
            HashMap<Int, IntArray>(person.size).also { m -> person.forEach { (k, l) -> m[k] = l.toIntArray() } },
            HashMap<String, IntArray>(tv.size).also { m -> tv.forEach { (k, l) -> m[k] = l.toIntArray() } },
            always.toIntArray(),
            HashMap<String, IntArray>(fa.size).also { m -> fa.forEach { (k, l) -> m[k] = l.toIntArray() } },
            HashMap<String, IntArray>(carriers.size).also { m -> carriers.forEach { (k, l) -> m[k] = l.toIntArray() } })
    }
    // 3.6.3: how many index builds are under way (scopeHead waits a little for one, then lets the page read the list
    // itself instead of holding it until the build is done).
    private val scopeIdxWarming = java.util.concurrent.atomic.AtomicInteger(0)
    private fun scopeIndexWarm() {
        scopeIdxWarming.incrementAndGet()
        Thread {
            try { synchronized(scopeListLock) { scopeIndexReady() } } catch (_: Throwable) {}
            finally { scopeIdxWarming.decrementAndGet() }
            // 3.6.9: then the wrestler/title/faction lookup, at background priority, outside the lock
            try {
                scopeWhoBuilding = true
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                // 3.6.10: not before the first page is ready (plus a second for what it does next), or 10 s after the start
                if (scopeWhoGo.count > 0L) {
                    val left = 10_000L - (SystemClock.uptimeMillis() - scopeStartedAt)
                    if (scopeWhoGo.await(left.coerceIn(0L, 10_000L), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        val r0 = SystemClock.uptimeMillis()
                        while (!scopeWhoAsked && SystemClock.uptimeMillis() - r0 < 1000) Thread.sleep(50)
                    }
                    scopeWhoGo.countDown()
                }
                val (idx, st) = synchronized(scopeListLock) { Pair(scopeIdx, scopeIdxStamp) }
                if (idx != null && scopeWho?.stamp != st) {
                    val w = scopeWhoBuild(idx, st)
                    synchronized(scopeListLock) { if (w != null && scopeIdxStamp == st) scopeWho = w }
                }
            } catch (_: Throwable) {}
            finally { scopeWhoBuilding = false }
        }.start()
    }

    private val scopeSplitLock = Any()
    private fun scopePrefs() = getSharedPreferences("starscope", MODE_PRIVATE)
    private fun scopeSplit(): Boolean = synchronized(scopeSplitLock) {
        if (sheetOn()) return false   // your build keeps its own list from the sheet
        try {
            val f = java.io.File(filesDir, "starscope.json")
            if (!f.exists() || f.length() == 0L) return false
            val p = scopePrefs()
            if (p.getLong("splitFrom", -1L) == f.lastModified()) return true
            val d = org.json.JSONObject(f.readText())
            val at = d.optString("at")
            val cards = d.optJSONObject("cards")
            val pub = d.optBoolean("public", false) && d.optInt("schema", 0) == 1 && cards != null
            if (pub) {
                val now = System.currentTimeMillis()
                val list = "{\"t\":" + now + ",\"s\":" + org.json.JSONObject.quote(at) + ",\"f\":" + now + ",\"pub\":true,\"map\":" + cards!!.toString() + "}"
                synchronized(scopeListLock) {
                    val tmp = java.io.File(filesDir, "scope_list.json.tmp"); val lf = java.io.File(filesDir, "scope_list.json")
                    tmp.writeText(list)
                    if (!tmp.renameTo(lf)) { lf.writeText(list); tmp.delete() }
                    java.io.File(filesDir, SCOPE_COMPACT).delete()
                    // 3.1.0: the compact copy pages read (assets/scopestore.js), made here once per download
                    try { writeScopeCompact(scopeCompact(cards!!, now, at)) } catch (_: Throwable) {}
                    scopeIndexWarm()
                }
                val ro = d.optJSONObject("roster") ?: org.json.JSONObject()
                java.io.File(filesDir, "scope_roster.json").writeText(ro.toString())
            }
            p.edit().putBoolean("public", pub).putString("at", at).putLong("splitFrom", f.lastModified()).apply()
            true
        } catch (_: Exception) { false }
    }
    private fun scopeFilePublic(): Boolean {
        val f = java.io.File(filesDir, "starscope.json")
        if (!f.exists() || f.length() == 0L) return false
        val p = scopePrefs()
        if (p.getLong("splitFrom", -1L) != f.lastModified()) scopeSplit()   // a file from before 2.132.0: split it once
        return p.getBoolean("public", false)
    }

    // Downloads the StarScope file with the schedule check (when the app comes to the front, at most every six hours),
    // with the last ETag, so an unchanged file costs almost nothing. Keeps the last good copy on any problem. Your own
    // build reads the sheet instead and skips this.
    private fun refreshScopeFile(): Boolean {
        if (BuildConfig.STARSCOPE_URL.isEmpty() || sheetOn()) return false
        var changed = false
        try {
            val prefs = getSharedPreferences("starscope", MODE_PRIVATE)
            val have = java.io.File(filesDir, "starscope.json")
            val c = java.net.URL(BuildConfig.STARSCOPE_URL).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 15000
            val etag = prefs.getString("etag", "") ?: ""
            if (etag.isNotEmpty() && have.exists()) c.setRequestProperty("If-None-Match", etag)
            if (c.responseCode == 200) {
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val j = org.json.JSONObject(body)
                if (j.optInt("schema", 0) == 1 && j.optJSONObject("cards") != null) {
                    val tmp = java.io.File(filesDir, "starscope.json.part")
                    tmp.writeText(body)
                    tmp.renameTo(have)
                    prefs.edit().putString("etag", c.getHeaderField("ETag") ?: "").apply()
                    changed = true
                    scopeSplit()   // 2.132.0: the list and roster pages read, made once here in the background
                }
            }
            c.disconnect()
        } catch (_: Exception) {}
        return changed
    }

    // An answer to a page script, the same way the sheet's answers are delivered.
    private fun pageReply(callback: String, reqId: String, text: String) {
        val js = "window." + callback + " && window." + callback + "(" + org.json.JSONObject.quote(reqId) + "," + org.json.JSONObject.quote(text) + ")"
        runOnUiThread { try { webView.evaluateJavascript(js, null) } catch (_: Exception) {} }
    }

    // One request to the private sheet whose answer nobody waits for (2.72.0: the "seen again" note).
    private fun sheetPostQuiet(body: org.json.JSONObject) {
        if (BuildConfig.VIDEO_INDEX_URL.isEmpty() || BuildConfig.VIDEO_INDEX_KEY.isEmpty()) return
        Thread {
            try {
                body.put("key", BuildConfig.VIDEO_INDEX_KEY)
                val c = java.net.URL(BuildConfig.VIDEO_INDEX_URL).openConnection() as java.net.HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.instanceFollowRedirects = true
                c.connectTimeout = 10000
                c.readTimeout = 20000
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                c.responseCode
                c.disconnect()
            } catch (_: Exception) {}
        }.start()
    }

    private fun isEmulator(): Boolean {
        val fp = android.os.Build.FINGERPRINT ?: ""
        val hw = android.os.Build.HARDWARE ?: ""
        val pr = android.os.Build.PRODUCT ?: ""
        return fp.startsWith("generic") || fp.contains("emulator") || hw == "goldfish" || hw == "ranchu" ||
            pr.startsWith("sdk") || pr.contains("emulator")
    }

    // The page's process is gone and its WebView can't be used again: report it, drop the dead WebView and rebuild
    // the screen. The first time within a minute it reopens the page that was showing; the second time the home page;
    // the third time the app closes, so a page that can't load doesn't restart forever.
    private fun recoverFromRendererGone(crashed: Boolean) {
        if (rendererDead) return
        rendererDead = true
        try { metrics.rendererGone(crashed) } catch (_: Exception) {}
        val now = SystemClock.uptimeMillis()
        if (rendererGoneAt == 0L || now - rendererGoneAt > 60000L) rendererGoneCount = 0
        rendererGoneAt = now
        rendererGoneCount++
        val url = lastNavigatedUrl
        resumeUrl = if (rendererGoneCount == 1 && url != null && isSiteHost(url)) url else null
        handler.removeCallbacksAndMessages(null)
        try {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        } catch (_: Exception) {}
        if (rendererGoneCount >= 3) finish() else recreate()
    }

    private fun startSplash() {
        splashLogo.animate()
            .alpha(1f)
            .setDuration(400)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    // Signed in: the loading bar appears under the logo and starts travelling.
    private fun showSplashProgress() {
        splashStartedAt = SystemClock.uptimeMillis()
        splashProgress.animate().alpha(1f).setDuration(400).setInterpolator(DecelerateInterpolator()).start()
        splashProgress.start()

        // Safety net: if the page never reports ready, still finish (with the full animation).
        handler.postDelayed({ requestSplashFinish() }, SPLASH_MAX_MS)
    }

    // Called when the page is ready. Waits until the bar has had a minimum time to travel, then runs
    // the finish sequence (bar fills to the end, sparkle burst) and only then fades the splash out.
    private fun requestSplashFinish() {
        if (splashDone || splashFinishing || authPending) return
        splashFinishing = true
        val elapsed = SystemClock.uptimeMillis() - splashStartedAt
        handler.postDelayed({
            splashProgress.finish { dismissSplash() }
        }, (SPLASH_MIN_FILL_MS - elapsed).coerceAtLeast(0L))
    }

    private fun onPageReady() {
        if (splashDone || splashDismissScheduled || authPending) return
        splashDismissScheduled = true
        val elapsed = SystemClock.uptimeMillis() - splashStartedAt
        handler.postDelayed({ requestSplashFinish() }, (SPLASH_MIN_MS - elapsed).coerceAtLeast(0L))
    }

    private fun dismissSplash() {
        if (splashDone) return
        splashDone = true
        refreshCursorVisibility()
        splashView.animate()
            .alpha(0f)
            .setDuration(800)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                root.removeView(splashView)
            }
            .start()
    }

    // ---------------------------------------------------------------- first-run guide and login

    // Hands over from the splash to the guide: the guide is put underneath, then the splash fades away
    // (its logo sits exactly where the guide's logo is, so only the bar disappears and the text arrives).
    private fun beginGuide() {
        splashDone = true
        showOnboarding()
        // Load the site's login page quietly now, so it is ready by the time "Log in" is pressed.
        awaitingLogin = true
        webView.loadUrl(LOGIN_URL)
    }

    // The page reports whether it looks signed in or out. The first answer of a launch decides between
    // the guide and the normal start; once the guide is up, a "signed in" answer from the login page
    // means the login worked.
    private fun onAuthReported(loggedOut: Boolean, path: String) {
        authLoggedOut = loggedOut
        if (authPending) {
            authPending = false
            handler.removeCallbacks(authTimeoutRunnable)
            if (loggedOut) {
                beginGuide()
            } else {
                showSplashProgress()
                onPageReady()
            }
            return
        }
        if (awaitingLogin && !loggedOut) loginSucceeded(path)
    }

    // Opened from the account menu by someone who is already signed in: same guide, but its buttons close it
    // (back to the page they were on) instead of heading for the login page.
    private var guideLangChanged = false

    private fun showGuideFromMenu() {
        if (onboardingShowing) return
        guideLangChanged = false
        showOnboarding(true)
    }

    private fun closeGuideFromMenu() {
        closeOnboarding()
        if (guideLangChanged) { guideLangChanged = false; webView.reload() }
    }

    private fun showOnboarding(fromMenu: Boolean = false) {
        onboardingShowing = true
        if (cursorMode) setCursorMode(false)
        // Keep the remote's focus inside the guide: nothing underneath may take it.
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        val v = OnboardingView(
            this,
            density,
            { if (fromMenu) closeGuideFromMenu() else startWebLogin() },
            { if (fromMenu) closeGuideFromMenu() else exitGuideToSite() },
            { lang ->
                // Chosen on the guide's first screen: remember it and reload the (hidden) login page in it.
                applyLanguage(lang)
                if (fromMenu) { guideLangChanged = true } else { webView.loadUrl(LOGIN_URL) }
            },
            fromMenu
        )
        onboardingView = v
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        if (splashView.parent != null) {
            // Under the splash, then the splash fades out.
            root.addView(v, root.indexOfChild(splashView), lp)
            splashView.animate().cancel()
            splashProgress.animate().alpha(0f).setDuration(250).start()
            splashView.animate()
                .alpha(0f)
                .setStartDelay(150)
                .setDuration(600)
                .withEndAction {
                    if (splashView.parent != null) root.removeView(splashView)
                    splashView.animate().setStartDelay(0)
                }
                .start()
        } else {
            v.alpha = 0f
            root.addView(v, lp)
            v.animate().alpha(1f).setDuration(400).start()
        }
        refreshCursorVisibility()
    }

    private fun closeOnboarding() {
        onboardingView?.let { root.removeView(it) }
        onboardingView = null
        onboardingShowing = false
        loginStarting = false
        loginRevealing = false
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        refreshCursorVisibility()
    }

    // Back out of the experience: the transition screen, then the signed-out main page.
    private fun exitGuideToSite() {
        awaitingLogin = false
        showLoginLogo(false)
        closeOnboarding()
        showPageTransitionOverlay()
        webView.loadUrl(START_URL)
    }

    // "Log in": fade the guide away onto the login page straight away, in whatever state it is in
    // (it has been loading quietly underneath since the guide appeared).
    private fun startWebLogin() {
        if (loginStarting) return
        loginStarting = true
        revealLogin()
    }

    private fun revealLogin() {
        val v = onboardingView ?: return
        if (loginRevealing) return
        loginRevealing = true
        v.animate().alpha(0f).setDuration(400).withEndAction {
            closeOnboarding()
            showLoginLogo(awaitingLogin)
        }.start()
    }

    // The login page no longer carries a logo above it (its own heading does that job).
    private var loginLogoView: ImageView? = null

    private fun showLoginLogo(show: Boolean) {
        loginLogoView?.visibility = View.GONE
    }

    // Signed in from the login page: the transition screen, then the main page (no second splash).
    // If the site already moved on to a page of its own, that page is simply left showing.
    private fun loginSucceeded(path: String) {
        awaitingLogin = false
        showLoginLogo(false)
        closeOnboarding()
        if (path.startsWith("/login")) {
            showPageTransitionOverlay()
            webView.loadUrl(START_URL)
        }
    }

    private fun showPageTransitionOverlay() {
        if (!splashDone || transitionShowing || onboardingShowing) return
        transitionShowing = true
        transitionShownAt = SystemClock.uptimeMillis()
        transitionFadeMs = 500L
        handler.removeCallbacks(hideTransitionRunnable)

        transitionOverlay.visibility = View.VISIBLE
        transitionOverlay.alpha = 1f
        root.bringChildToFront(transitionOverlay)
        if (::cursorView.isInitialized) {
            root.bringChildToFront(cursorView)
        }
        transitionView.startAnimation()
        updateTransitionStrip()

        // The longest it stays up. It lifts sooner when the page reports that its first screenful is ready (onTransitionReady).
        handler.postDelayed(hideTransitionRunnable, TRANSITION_MAX_MS)
    }

    // Pages the app draws itself on top of a site address (My Favorites, tag teams, top rated, wrestler, championship,
    // StarScope, Recently Watched, faction, eras, events, community). A championship's video list (tvb) is the site's
    // own list, so it is not one of these.
    private fun isAppDrawnUrl(url: String?): Boolean {
        if (url == null || !isSiteHost(url)) return false
        val q = try { android.net.Uri.parse(url).encodedQuery ?: "" } catch (_: Exception) { "" }
        if (q.isEmpty()) return false
        if (Regex("(^|&)tvb=").containsMatchIn(q)) return false
        return Regex("(^|&)tv(fav|teams|team|top|wr|ch|scope|recent|faction|era|ev|comm)=").containsMatchIn(q)
    }

    private fun showAppCover() {
        if (!splashDone || transitionShowing || onboardingShowing) return
        val v = appCover ?: return
        v.animate().cancel()
        v.alpha = 1f
        v.visibility = View.VISIBLE
        handler.removeCallbacks(hideAppCoverRunnable)
        handler.postDelayed(hideAppCoverRunnable, APP_COVER_MAX_MS)
    }

    // The app's page is on screen (assets/pageready.js): take the cover away.
    private fun onAppPageDrawn(seq: Int) {
        if (seq != navSeq) return
        handler.removeCallbacks(hideAppCoverRunnable)
        handler.post(hideAppCoverRunnable)
    }

    // The page says its first screenful is ready (assets/pageready.js). Lift the transition screen now, but never before
    // it has been up for TRANSITION_MIN_MS (so it doesn't flicker), and with a shorter fade. A report from an earlier
    // page (seq no longer current) is ignored.
    private fun onTransitionReady(seq: Int) {
        if (!transitionShowing || seq != navSeq) return
        val shown = SystemClock.uptimeMillis() - transitionShownAt
        transitionFadeMs = 300L
        handler.removeCallbacks(hideTransitionRunnable)
        handler.postDelayed(hideTransitionRunnable, (TRANSITION_MIN_MS - shown).coerceAtLeast(0L))
    }

    // ---------------------------------------------------------------- schedule

    // The schedule list: the copy downloaded by refreshScheduleAsync() or the one bundled in assets, whichever is newer.
    // Asset scripts are read from the APK once and kept (2.73.0): every page load used to read about 335 KB of them
    // again, twice. Only used on the main thread.
    private val assetCache = HashMap<String, String>()
    private fun assetText(name: String): String = assetCache.getOrPut(name) {
        try { assets.open(name).bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
    }

    // 3.6.0: an asset script (one function that runs at once) cut just after its own page check (`guard`, a whole line
    // ending in "return;"), with the function closed there. Everything above that line is what the script shares with
    // every page; everything below only ever ran on its own page. The whole script when the line isn't found.
    private fun assetHead(name: String, guard: String): String = assetCache.getOrPut("head:$name") {
        val full = assetText(name)
        val i = full.indexOf("\n" + guard + "\n")
        if (i < 0 || !full.trimStart().startsWith("(function(){") || !full.trimEnd().endsWith("})();")) full
        else full.substring(0, i + 1 + guard.length) + "\n})();\n"
    }

    // 3.6.16: kept once worked out, until one of what it is made from changes (the downloaded schedule, the daily file,
    // the roster file, the PPV shows bought here; the bundled one only changes with the app). Every ask used to read and
    // merge all of them again: a cold home's live tiles waited 0.99 s for it (page_ready menu_top lSched), and the
    // show-names script asks on every page. Also worked out in the background at start (scheduleWarm).
    private val schedLock = Any()
    private var schedKey = ""
    private var schedKept = ""
    private fun scheduleInputsKey(): String {
        fun st(name: String): String { val f = java.io.File(filesDir, name); return f.lastModified().toString() + ":" + f.length() }
        val owned = getSharedPreferences("sched", MODE_PRIVATE).getString("ppvOwned", "") ?: ""
        return st("schedule.json") + "|" + st("daily.json") + "|" + st("roster.json") + "|" + owned.hashCode() + ":" + owned.length
    }
    private fun scheduleText(): String {
        val key = scheduleInputsKey()
        synchronized(schedLock) { if (key == schedKey && schedKept.isNotEmpty()) return schedKept }
        val t = withLearnedWatch(withRosterPpv(scheduleTextRaw()))
        synchronized(schedLock) { schedKey = key; schedKept = t }
        return t
    }
    private fun scheduleWarm() {
        Thread {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                scheduleText()
            } catch (_: Throwable) {}
        }.start()
    }

    // The roster file's "ppv" section (2.79.0) marks shows as PPV without a new build, before Stagecrowd lists them:
    //   "ppv": { "20261129-hamamatsu": {}, "<id>": { "page": "...", "url": "...", "sale_start": "..." }, "<id>": false }
    // A key can also be a Japan-time date, "2027-02-11" (2.79.1), for a show not on the schedule yet: it marks the
    // Stardom show(s) that day once they appear. An event id key wins over a date key.
    // {} marks the show as PPV (shown as "not on sale yet" until it has a page or url); fields given replace the ones
    // in the schedule; false takes a wrong PPV mark off.
    private fun withRosterPpv(text: String): String {
        val r = rosterData()?.optJSONObject("ppv") ?: return text
        if (r.length() == 0) return text
        return try {
            val j = org.json.JSONObject(text)
            val a = j.optJSONArray("events") ?: return text
            for (i in 0 until a.length()) {
                val e = a.getJSONObject(i)
                val id = e.optString("id")
                val day = e.optString("start").take(10)
                val key = if (r.has(id)) id else if (day.length == 10 && e.optBoolean("own", true) && r.has(day)) day else continue
                val v = r.get(key)
                if (v == false) { e.remove("ppv"); continue }
                val o = v as? org.json.JSONObject ?: continue
                val p = e.optJSONObject("ppv") ?: org.json.JSONObject().also { e.put("ppv", it) }
                val ks = o.keys()
                while (ks.hasNext()) { val k = ks.next(); p.put(k, o.get(k)) }
            }
            j.toString()
        } catch (_: Exception) { text }
    }

    // A replay address the app learned by playing a PPV (see ppvPlayed) fills in an event that has none.
    private fun withLearnedWatch(text: String): String {
        try {
            val o = org.json.JSONObject(getSharedPreferences("sched", MODE_PRIVATE).getString("ppvOwned", "{}") ?: "{}")
            if (o.length() == 0) return text
            val j = org.json.JSONObject(text)
            val a = j.optJSONArray("events") ?: return text
            for (i in 0 until a.length()) {
                val e = a.getJSONObject(i)
                val p = e.optJSONObject("ppv") ?: continue
                val u = o.optJSONObject(e.optString("id"))?.optString("url", "") ?: ""
                if (u.isNotEmpty() && p.optString("watch_url").isEmpty()) p.put("watch_url", u)
            }
            return j.toString()
        } catch (_: Exception) { return text }
    }

    // Tag Teams settings: assets/tag_teams.json merged with the downloaded roster file (filesDir/roster.json, from the
    // roster-data branch, docs/ROSTER.md). roster.tagTeams.add joins "extra" (same pair = the roster's entry wins),
    // .remove lists pairs to hide ("A & B", either order), .spell and .factionNames join the bundled ones. Adds
    // "roster": { updated, adds, removes } (or "none") for the line under the All Tag Teams list.
    private fun rosterTagTeams(): String {
        val bundled = assetText("tag_teams.json")
        return try {
            val base = org.json.JSONObject(bundled)
            val rj = rosterData()
            // Tag League years (teams.js "Tag League"): the bundled ones, then the roster file's, a year replaced whole.
            val tl = base.optJSONObject("tagLeague") ?: org.json.JSONObject()
            rj?.optJSONObject("tagLeague")?.let { r -> val ks = r.keys(); while (ks.hasNext()) { val k = ks.next(); r.optJSONObject(k)?.let { tl.put(k, it) } } }
            base.put("tagLeague", tl)
            // Tag League points (docs/LEAGUE_POINTS.md): the bundled years, then the daily file's league.tag.<year>
            // (written by Muse), a year replaced whole when its "updated" date is the same or newer.
            try {
                val lp = base.optJSONObject("leaguePoints") ?: org.json.JSONObject()
                val dt = dailyData()?.optJSONObject("league")?.optJSONObject("tag")
                if (dt != null) {
                    val ks = dt.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        val d = dt.optJSONObject(k) ?: continue
                        if (d.optJSONArray("points") == null || d.optString("updated").isEmpty()) continue
                        val have = lp.optJSONObject(k)?.optString("updated") ?: ""
                        if (d.optString("updated") >= have) lp.put(k, d)
                    }
                }
                base.put("leaguePoints", lp)
            } catch (_: Exception) {}
            val tt = rj?.optJSONObject("tagTeams") ?: org.json.JSONObject()
            val updated = rj?.optString("updated") ?: ""
            if (rj == null) { base.put("roster", org.json.JSONObject().put("state", "none")); return base.toString() }
            fun pairKey(a: org.json.JSONArray?): String {
                if (a == null || a.length() != 2) return ""
                return listOf(a.optString(0), a.optString(1)).map { it.trim().lowercase() }.sorted().joinToString("|")
            }
            val extra = base.optJSONArray("extra") ?: org.json.JSONArray()
            val byKey = LinkedHashMap<String, org.json.JSONObject>()
            for (i in 0 until extra.length()) extra.optJSONObject(i)?.let { o -> pairKey(o.optJSONArray("members")).takeIf { it.isNotEmpty() }?.let { byKey[it] = o } }
            val add = tt.optJSONArray("add") ?: org.json.JSONArray()
            var adds = 0
            for (i in 0 until add.length()) add.optJSONObject(i)?.let { o -> pairKey(o.optJSONArray("members")).takeIf { it.isNotEmpty() }?.let { byKey[it] = o; adds++ } }
            val merged = org.json.JSONArray(); byKey.values.forEach { merged.put(it) }
            base.put("extra", merged)
            val hide = org.json.JSONArray()
            val rm = tt.optJSONArray("remove") ?: org.json.JSONArray()
            for (i in 0 until rm.length()) {
                val parts = rm.optString(i).split("&").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                if (parts.size == 2) hide.put(parts.sorted().joinToString("|"))
            }
            base.put("hide", hide)
            val spell = base.optJSONObject("spell") ?: org.json.JSONObject()
            tt.optJSONObject("spell")?.let { s2 -> val ks = s2.keys(); while (ks.hasNext()) { val k = ks.next(); spell.put(k, s2.optString(k)) } }
            base.put("spell", spell)
            val fn = base.optJSONArray("factionNames") ?: org.json.JSONArray()
            val have = HashSet<String>(); for (i in 0 until fn.length()) have.add(fn.optString(i))
            tt.optJSONArray("factionNames")?.let { a -> for (i in 0 until a.length()) if (have.add(a.optString(i))) fn.put(a.optString(i)) }
            base.put("factionNames", fn)
            val fs = rosterFactionsStats()
            base.put("roster", org.json.JSONObject().put("state", "ok").put("updated", updated).put("adds", adds).put("removes", hide.length())
                .put("factions", fs[0]).put("members", fs[1]).put("pastAdds", fs[2]).put("pastRemoves", fs[3]))
            base.toString()
        } catch (_: Exception) { bundled }
    }

    // Match types: assets/match_types.json with the roster file's "matchTypes" applied: { "<id>": { fields } } replaces
    // those fields on the match type with that id (search words, title patterns, alts), so a category rule can be fixed
    // without a new APK.
    private fun rosterMatchTypes(): String = rosterMatchTypes(true)   // the Titles & tournaments group is in every build since 2.47.1

    // includePrivate: keep the private groups (Titles & tournaments) even in a public build; used by the app-drawn
    // wrestler page's tabs, which are in every build (2.47.0)
    private fun rosterMatchTypes(includePrivate: Boolean): String {
        val bundled = assetText("match_types.json")
        return try {
            val base = org.json.JSONObject(bundled)
            val all = base.optJSONArray("groups") ?: return bundled
            // public builds leave out the private groups (Titles & tournaments)
            val groups = org.json.JSONArray()
            for (g in 0 until all.length()) all.optJSONObject(g)?.let { if (includePrivate || !it.optBoolean("private")) groups.put(it) }
            base.put("groups", groups)
            // "debuts": {name: "YYYY-MM-DD"}; the roster file's entries add to and override the bundled ones
            rosterData()?.optJSONObject("debuts")?.let { rd ->
                val deb = base.optJSONObject("debuts") ?: org.json.JSONObject().also { base.put("debuts", it) }
                val ks = rd.keys(); while (ks.hasNext()) { val k = ks.next(); deb.put(k, rd.get(k)) }
            }
            val mt = rosterData()?.optJSONObject("matchTypes") ?: return base.toString()
            for (g in 0 until groups.length()) {
                val items = groups.optJSONObject(g)?.optJSONArray("items") ?: continue
                for (i in 0 until items.length()) {
                    val it = items.optJSONObject(i) ?: continue
                    val ch = mt.optJSONObject(it.optString("id")) ?: continue
                    val ks = ch.keys(); while (ks.hasNext()) { val k = ks.next(); it.put(k, ch.get(k)) }
                }
            }
            base.toString()
        } catch (_: Exception) { bundled }
    }

    // The downloaded roster file (filesDir/roster.json), read once per change of the file; null when there is none.
    private var rosterCache: org.json.JSONObject? = null
    private var rosterStamp = -1L
    @Synchronized
    private fun rosterData(): org.json.JSONObject? {
        return try {
            val f = java.io.File(filesDir, "roster.json")
            if (!f.exists() || f.length() == 0L) return null
            if (f.lastModified() != rosterStamp || rosterCache == null) {
                rosterCache = org.json.JSONObject(f.readText())
                rosterStamp = f.lastModified()
            }
            rosterCache
        } catch (_: Exception) { rosterCache }   // 2.121.2: a read that fails keeps the last good copy (was null: every roster setting fell back)
    }

    // Factions: assets/factions.json with the roster file's "factions" applied, in this order:
    //   remove  - faction ids to take out;
    //   set     - whole faction entries (same fields as factions.json): one with an id already there replaces it in
    //             place, a new current faction goes before the former ones, a new former faction goes at the end;
    //   members - { "<faction id>": { "add": [{name, search, ja}], "remove": ["Name"] } }; an added member with a
    //             name already in that faction replaces it.
    // Current Wrestlers is everyone in the current factions (including Unaffiliated), so moving a wrestler is a
    // remove in one faction and an add in another.
    // 3.6.6: the merged lists are kept until the roster file changes. Pages ask for them many times (the menu alone
    // three times as it loads), and each answer used to read, merge and write out the whole list again: slow just after
    // the app starts, when its code isn't compiled yet.
    private fun rosterKey(): Long {
        val f = java.io.File(filesDir, "roster.json")
        return if (f.exists()) f.lastModified() * 31 + f.length() else -1L
    }
    @Volatile private var rosterFacCache: Pair<Long, String>? = null
    @Volatile private var rosterPastCache: Pair<Long, String>? = null
    private fun rosterFactions(): String {
        val k = rosterKey()
        rosterFacCache?.let { if (it.first == k) return it.second }
        return rosterFactionsBuild().also { rosterFacCache = Pair(k, it) }
    }
    private fun rosterPast(): String {
        val k = rosterKey()
        rosterPastCache?.let { if (it.first == k) return it.second }
        return rosterPastBuild().also { rosterPastCache = Pair(k, it) }
    }
    private fun rosterFactionsBuild(): String {
        val bundled = assetText("factions.json")
        return try {
            val base = org.json.JSONObject(bundled)
            val fr = rosterData()?.optJSONObject("factions") ?: return bundled
            val list = ArrayList<org.json.JSONObject>()
            val arr = base.optJSONArray("factions") ?: org.json.JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
            val rm = HashSet<String>()
            fr.optJSONArray("remove")?.let { a -> for (i in 0 until a.length()) rm.add(a.optString(i)) }
            list.removeAll { it.optString("id") in rm }
            fr.optJSONArray("set")?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val id = o.optString("id"); if (id.isEmpty()) continue
                    val at = list.indexOfFirst { it.optString("id") == id }
                    if (at >= 0) list[at] = o
                    else if (o.optBoolean("former")) list.add(o)
                    else { val f0 = list.indexOfFirst { it.optBoolean("former") }; if (f0 >= 0) list.add(f0, o) else list.add(o) }
                }
            }
            fr.optJSONObject("members")?.let { mm ->
                val ids = mm.keys()
                while (ids.hasNext()) {
                    val id = ids.next()
                    val fac = list.firstOrNull { it.optString("id") == id } ?: continue
                    val ch = mm.optJSONObject(id) ?: continue
                    val mem = ArrayList<org.json.JSONObject>()
                    val ma = fac.optJSONArray("members") ?: org.json.JSONArray()
                    for (i in 0 until ma.length()) ma.optJSONObject(i)?.let { mem.add(it) }
                    val gone = HashSet<String>()
                    ch.optJSONArray("remove")?.let { a -> for (i in 0 until a.length()) gone.add(a.optString(i).trim().lowercase()) }
                    mem.removeAll { it.optString("name").trim().lowercase() in gone }
                    ch.optJSONArray("add")?.let { a ->
                        for (i in 0 until a.length()) {
                            val o = a.optJSONObject(i) ?: continue
                            val n = o.optString("name").trim(); if (n.isEmpty()) continue
                            if (!o.has("search")) o.put("search", n)
                            val at = mem.indexOfFirst { it.optString("name").trim().lowercase() == n.lowercase() }
                            if (at >= 0) mem[at] = o else mem.add(o)
                        }
                    }
                    val out = org.json.JSONArray(); mem.forEach { out.put(it) }
                    fac.put("members", out)
                }
            }
            val out = org.json.JSONArray(); list.forEach { out.put(it) }
            base.put("factions", out)
            base.toString()
        } catch (_: Exception) { bundled }
    }

    // Past wrestlers: assets/past_wrestlers.json with the roster file's "past" applied: "remove" (names) first, then
    // "add" ({name, search, ja}; same name = replaced). Kept in alphabetical order.
    private fun rosterPastBuild(): String {
        val bundled = assetText("past_wrestlers.json")
        return try {
            val base = org.json.JSONObject(bundled)
            val pr = rosterData()?.optJSONObject("past") ?: return bundled
            val list = ArrayList<org.json.JSONObject>()
            val arr = base.optJSONArray("past") ?: org.json.JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
            val gone = HashSet<String>()
            pr.optJSONArray("remove")?.let { a -> for (i in 0 until a.length()) gone.add(a.optString(i).trim().lowercase()) }
            list.removeAll { it.optString("name").trim().lowercase() in gone }
            pr.optJSONArray("add")?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val n = o.optString("name").trim(); if (n.isEmpty()) continue
                    if (!o.has("search")) o.put("search", n)
                    val at = list.indexOfFirst { it.optString("name").trim().lowercase() == n.lowercase() }
                    if (at >= 0) list[at] = o else list.add(o)
                }
            }
            list.sortBy { it.optString("name").lowercase() }
            val out = org.json.JSONArray(); list.forEach { out.put(it) }
            base.put("past", out)
            base.toString()
        } catch (_: Exception) { bundled }
    }

    // 3.0.1: the names to try for a wrestler's picture: the name asked for, then, when it is one of the other names a
    // past wrestler was billed under (past_wrestlers.json "aka", e.g. Kairi Hojo), her shown name and search name.
    // The aka list is read again only when the past list changes.
    @Volatile private var akaCache: Pair<String, Map<String, List<String>>>? = null
    // A sequence, so the aka list is only looked at when the name itself has no picture.
    private fun photoNames(name: String): Sequence<String> = sequence { yield(name); yieldAll(akaNames(name)) }
    private fun akaNames(name: String): List<String> {
        val out = ArrayList<String>()
        try {
            val txt = rosterPast()
            val c = akaCache
            val map = if (c != null && c.first == txt) c.second else {
                val m = HashMap<String, List<String>>()
                val arr = org.json.JSONObject(txt).optJSONArray("past") ?: org.json.JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val aka = o.optJSONArray("aka") ?: continue
                    val main = listOf(o.optString("name"), o.optString("search")).filter { it.isNotBlank() }
                    for (j in 0 until aka.length()) { val a = aka.optString(j).trim().lowercase(); if (a.isNotEmpty()) m[a] = main }
                }
                akaCache = Pair(txt, m); m
            }
            map[name.trim().lowercase()]?.let { l -> l.forEach { if (!it.equals(name, true)) out.add(it) } }
        } catch (_: Exception) {}
        return out
    }

    // For the roster line: [factions set or removed, member changes, past added, past removed] in the roster file.
    private fun rosterFactionsStats(): IntArray {
        val r = IntArray(4)
        try {
            val rj = rosterData() ?: return r
            rj.optJSONObject("factions")?.let { f ->
                r[0] = (f.optJSONArray("set")?.length() ?: 0) + (f.optJSONArray("remove")?.length() ?: 0)
                f.optJSONObject("members")?.let { mm ->
                    val ks = mm.keys()
                    while (ks.hasNext()) { val c = mm.optJSONObject(ks.next()) ?: continue; r[1] += (c.optJSONArray("add")?.length() ?: 0) + (c.optJSONArray("remove")?.length() ?: 0) }
                }
            }
            rj.optJSONObject("past")?.let { p -> r[2] = p.optJSONArray("add")?.length() ?: 0; r[3] = p.optJSONArray("remove")?.length() ?: 0 }
        } catch (_: Exception) {}
        return r
    }

    // Downloads the roster file (one small request to GitHub, never to the Stardom sites), at most once per schedule
    // refresh. Sends the last ETag so an unchanged file comes back empty (304). The last good copy stays on any failure.
    private fun refreshRoster(): Boolean {
        if (BuildConfig.ROSTER_URL.isEmpty()) return false
        var changed = false
        try {
            val prefs = getSharedPreferences("roster", MODE_PRIVATE)
            val have = java.io.File(filesDir, "roster.json")
            val c = java.net.URL(BuildConfig.ROSTER_URL).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            val etag = prefs.getString("etag", "") ?: ""
            if (etag.isNotEmpty() && have.exists()) c.setRequestProperty("If-None-Match", etag)
            val code = c.responseCode
            if (code == 200) {
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val rj = org.json.JSONObject(body)
                if (rj.optJSONObject("tagTeams") != null || rj.optJSONObject("factions") != null || rj.optJSONObject("past") != null || rj.optJSONObject("tagLeague") != null || rj.optJSONObject("matchTypes") != null || rj.optJSONObject("ppv") != null || rj.optJSONObject("showWords") != null || rj.optJSONObject("matchWords") != null) {
                    // 2.121.2: written to a temporary file and moved into place, so a page reading the roster file while
                    // it downloads never sees half a file (StarScope's complete years then fell back to 2024 to 2026).
                    val old = try { if (have.exists()) have.readText() else "" } catch (_: Exception) { "" }
                    val tmp = java.io.File(filesDir, "roster.json.tmp")
                    tmp.writeText(body)
                    if (!tmp.renameTo(have)) { have.writeText(body); tmp.delete() }
                    prefs.edit().putString("etag", c.getHeaderField("ETag") ?: "").apply()
                    changed = old != body
                }
            }
            c.disconnect()
        } catch (_: Exception) {}
        return changed
    }

    // The daily file (assets-independent copy in filesDir) published by the daily job: schedule, lineage.titles, status.
    // Read once per change of the file; null when there is none or it cannot be read.
    private var dailyCache: org.json.JSONObject? = null
    private var dailyStamp = -1L
    @Synchronized
    private fun dailyData(): org.json.JSONObject? {
        return try {
            val f = java.io.File(filesDir, "daily.json")
            if (!f.exists() || f.length() == 0L) return null
            if (f.lastModified() != dailyStamp || dailyCache == null) {
                dailyCache = org.json.JSONObject(f.readText())
                dailyStamp = f.lastModified()
            }
            dailyCache
        } catch (_: Exception) { null }
    }

    // A lineage from the daily file, only when it is complete and has at least as many reigns as the bundled one
    // (so an app update with newer bundled data is never undone by an older daily file).
    private fun dailyLineage(id: String, bundled: String): String? {
        return try {
            val t = dailyData()?.optJSONObject("lineage")?.optJSONObject("titles")?.optJSONObject(id) ?: return null
            val reigns = t.optJSONArray("reigns") ?: return null
            if (reigns.length() == 0 || t.optString("title").isEmpty()) return null
            val bj = if (bundled.isEmpty()) null else org.json.JSONObject(bundled)
            val have = bj?.optJSONArray("reigns")?.length() ?: 0
            // 2.121.4: a lineage file marked "pinned" (dates the app owner confirmed) keeps its reigns unless the daily
            // file has more of them (the daily file still said Kawaii of Kawaii began 2026-07-02).
            if (bj?.optBoolean("pinned") == true) return if (reigns.length() > have) t.toString() else null
            if (reigns.length() >= have) t.toString() else null
        } catch (_: Exception) { null }
    }

    private fun scheduleTextRaw(): String {
        var downloaded = ""
        try {
            val f = java.io.File(filesDir, "schedule.json")
            if (f.exists() && f.length() > 0) downloaded = f.readText()
        } catch (_: Exception) {}
        val bundled = try { assets.open("schedule.json").bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
        // The daily file's schedule is a third candidate; the newest "updated" of the downloaded copies wins.
        try {
            val ds = dailyData()?.optJSONObject("schedule")
            if (ds != null && ds.optJSONArray("events") != null) {
                val dtext = ds.toString()
                if (downloaded.isEmpty() || ds.optString("updated", "") > org.json.JSONObject(downloaded).optString("updated", "")) downloaded = dtext
            }
        } catch (_: Exception) {}
        if (downloaded.isEmpty()) return bundled
        if (bundled.isEmpty()) return downloaded
        return try {
            val d = org.json.JSONObject(downloaded).optString("updated", "")
            val b = org.json.JSONObject(bundled).optString("updated", "")
            if (b > d) bundled else withBundledPpv(downloaded, bundled)
        } catch (_: Exception) { bundled }
    }

    // PPV shows (sold and streamed by Stagecrowd) are not on the schedule site the daily job reads, so they live in the
    // bundled file. Add the bundled PPV shows the downloaded copy is missing, and fill in PPV details it lacks.
    private fun withBundledPpv(downloaded: String, bundled: String): String = try {
        val dj = org.json.JSONObject(downloaded)
        val de = dj.optJSONArray("events") ?: org.json.JSONArray()
        val have = HashMap<String, org.json.JSONObject>()
        for (i in 0 until de.length()) de.getJSONObject(i).let { have[it.optString("id")] = it }
        val be = org.json.JSONObject(bundled).optJSONArray("events") ?: org.json.JSONArray()
        for (i in 0 until be.length()) {
            val e = be.getJSONObject(i)
            val bp = e.optJSONObject("ppv") ?: continue
            val d = have[e.optString("id")]
            if (d == null) { de.put(e); continue }
            // Event is in both: the downloaded PPV details win, the bundled ones fill whatever it lacks
            // (for example the watch page, which the news posts do not carry).
            val dp = d.optJSONObject("ppv") ?: org.json.JSONObject().also { d.put("ppv", it) }
            val ks = bp.keys()
            while (ks.hasNext()) { val k = ks.next(); if (!dp.has(k)) dp.put(k, bp.get(k)) }
        }
        dj.put("events", de)
        dj.toString()
    } catch (_: Exception) { downloaded }

    // Checked each time the app comes to the front (onResume), at most once every six hours, and straight away the
    // first time a new version runs. The daily file and the schedule-only file are both read; the schedule with the
    // newest "updated" wins (scheduleTextRaw). The last good copy stays if anything fails.
    private val scheduleRefreshing = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var postersChecked = false

    override fun onResume() {
        super.onResume()
        refreshScheduleAsync()
        if (::webView.isInitialized) metrics.resume(webView.url)
    }

    // Ask StarScope's voice input (3.2.0; 3.2.1: listened to in the app). The speech recognizer runs inside the app (no
    // screen of its own), so what is heard is typed out on the page as it comes (window.__tvAskVoice) and the final
    // words go to window.__tvAskHeard. The microphone permission is your build's only (src/privatevoice) and is asked
    // for once. With no recognizer on the TV, the system's speech screen is tried instead.
    private val ASK_VOICE_REQ = 4207
    private val ASK_PERM_REQ = 4208
    private var askRec: android.speech.SpeechRecognizer? = null
    private var askPendingLang: String? = null
    private fun askJs(js: String) { runOnUiThread { try { webView.evaluateJavascript(js, null) } catch (_: Exception) {} } }
    private fun askHeard(text: String?, error: String?) {
        askJs("window.__tvAskHeard && window.__tvAskHeard(" + (if (text == null) "null" else org.json.JSONObject.quote(text)) + "," + (if (error == null) "null" else org.json.JSONObject.quote(error)) + ")")
    }
    private fun askEvent(ev: String, detail: String) {
        askJs("window.__tvAskVoice && window.__tvAskVoice(" + org.json.JSONObject.quote(ev) + "," + org.json.JSONObject.quote(detail) + ")")
    }
    private fun askErrName(e: Int): String = when (e) {
        android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
        android.speech.SpeechRecognizer.ERROR_NETWORK -> "network"
        android.speech.SpeechRecognizer.ERROR_AUDIO -> "audio (no microphone input)"
        android.speech.SpeechRecognizer.ERROR_SERVER -> "server"
        android.speech.SpeechRecognizer.ERROR_CLIENT -> "client"
        android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no speech heard"
        android.speech.SpeechRecognizer.ERROR_NO_MATCH -> "no match"
        android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "no microphone permission"
        else -> "error $e"
    }
    private fun askIntent(lang: String): android.content.Intent =
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, if (lang == "ja") "ja-JP" else "en-US")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, if (lang == "ja") "StarScopeに質問" else "Ask StarScope")
            .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
    fun stopAskVoice() {
        try { askRec?.cancel(); askRec?.destroy() } catch (_: Exception) {}
        askRec = null
    }
    fun startAskVoice(lang: String) {
        stopAskVoice()
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            askEvent("mode", "no in-app recognizer: system speech screen")
            try { startActivityForResult(askIntent(lang), ASK_VOICE_REQ) }
            catch (_: android.content.ActivityNotFoundException) { askHeard(null, "no voice input on this TV") }
            catch (e: Exception) { askHeard(null, e.message ?: e.javaClass.simpleName) }
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askPendingLang = lang
            askEvent("perm", "asking for the microphone")
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), ASK_PERM_REQ)
            return
        }
        val r = try { android.speech.SpeechRecognizer.createSpeechRecognizer(this) } catch (e: Exception) { askHeard(null, "recognizer: " + (e.message ?: e.javaClass.simpleName)); return }
        askRec = r
        askEvent("mode", "in-app recognizer (" + (if (lang == "ja") "ja-JP" else "en-US") + ")")
        r.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { askEvent("ready", "") }
            override fun onBeginningOfSpeech() { askEvent("speech", "") }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { askEvent("end", "") }
            override fun onError(error: Int) {
                if (askRec !== r) return
                stopAskVoice()
                askHeard(null, askErrName(error))
            }
            override fun onResults(results: Bundle?) {
                if (askRec !== r) return
                val heard = results?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                stopAskVoice()
                if (heard.isNullOrEmpty()) askHeard(null, "no match") else askHeard(heard, null)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val p = partialResults?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!p.isNullOrBlank()) askEvent("partial", p)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { r.startListening(askIntent(lang)) } catch (e: Exception) { stopAskVoice(); askHeard(null, "start: " + (e.message ?: e.javaClass.simpleName)) }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != ASK_PERM_REQ) return
        val lang = askPendingLang ?: "en"
        askPendingLang = null
        if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) startAskVoice(lang)
        else askHeard(null, "no microphone permission")
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != ASK_VOICE_REQ) return
        val heard = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (resultCode == RESULT_OK && !heard.isNullOrEmpty()) askHeard(heard, null)
        else askHeard(null, "speech screen: " + (if (resultCode == RESULT_CANCELED) "cancelled" else "result $resultCode") + (if (data == null) ", no data" else ""))
    }

    override fun onPause() {
        metrics.pause()
        super.onPause()
    }

    // Out of sight (Home, another app, TV off): the page stops its video, timers and background requests (2.68.9).
    // Done in onStop, not onPause, so an overlay drawn over the app (a voice assistant, a system dialog) changes nothing.
    override fun onStop() {
        stopAskVoice()   // 3.2.1: Ask StarScope stops listening when the app is out of sight
        if (::webView.isInitialized && !rendererDead) {
            try { webView.onPause(); webView.pauseTimers() } catch (_: Exception) {}
        }
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        if (::webView.isInitialized && !rendererDead) {
            try { webView.resumeTimers(); webView.onResume() } catch (_: Exception) {}
        }
    }

    private fun refreshScheduleAsync() {
        val prefs = getSharedPreferences("sched", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val newVersion = prefs.getInt("ver", -1) != BuildConfig.VERSION_CODE
        // 2.132.0: a TV with no StarScope file yet (a new install) gets it first, straight away, during the launch splash.
        val scopeMissing = BuildConfig.STARSCOPE_URL.isNotEmpty() && !sheetOn() && !java.io.File(filesDir, "starscope.json").exists()
        val due = newVersion || scopeMissing || now - prefs.getLong("last", 0L) >= 6L * 3600L * 1000L
        if (!due && postersChecked) return
        if (!scheduleRefreshing.compareAndSet(false, true)) return
        Thread {
            var bgOn = false
            val changes = ArrayList<String>()
            val changesJa = ArrayList<String>()
            try {
                var gotDaily = false
                var gotSchedule = false
                var scopeFirst = false
                if (scopeMissing) {
                    scopeFirst = true
                    bgBegin("scope", "Getting StarScope", "StarScopeを取得中")
                    val ok = refreshScopeFile()
                    bgEnd("scope", ok, if (ok) "StarScope ready" else null, if (ok) "StarScopeの準備ができました" else null, ok)
                    if (ok) runOnUiThread { try { webView.evaluateJavascript("window.__tvCardsRefresh && window.__tvCardsRefresh()", null) } catch (_: Exception) {} }
                }
                if (due) {
                    bgOn = true
                    bgBegin("data", "Checking schedule, roster and titles", "スケジュール・ロスター・王座を確認中")
                    // The daily file: it carries the schedule and the lineages.
                    try {
                        val dc = java.net.URL(BuildConfig.DAILY_URL).openConnection() as java.net.HttpURLConnection
                        dc.connectTimeout = 8000
                        dc.readTimeout = 15000
                        val dbody = dc.inputStream.bufferedReader().use { it.readText() }
                        dc.disconnect()
                        val dj = org.json.JSONObject(dbody)
                        val okSched = (dj.optJSONObject("schedule")?.optJSONArray("events")?.length() ?: 0) > 0
                        val okLin = dj.optJSONObject("lineage")?.optJSONObject("titles") != null
                        if (okSched && okLin) {
                            val df = java.io.File(filesDir, "daily.json")
                            val old = try { if (df.exists()) df.readText() else "" } catch (_: Exception) { "" }
                            df.writeText(dbody)
                            gotDaily = true
                            if (old != dbody) { changes.add("schedule and titles"); changesJa.add("スケジュール・王座") }
                        }
                    } catch (_: Exception) {}
                    // The schedule-only file is read too, so whichever job ran last (and fixed the most) wins.
                    try {
                        val conn = java.net.URL(BuildConfig.SCHEDULE_URL).openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 8000
                        conn.readTimeout = 8000
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        conn.disconnect()
                        val j = org.json.JSONObject(body)
                        if (j.optJSONArray("events") != null) {
                            val sf = java.io.File(filesDir, "schedule.json")
                            val old = try { if (sf.exists()) sf.readText() else "" } catch (_: Exception) { "" }
                            sf.writeText(body)
                            gotSchedule = true
                            if (old != body && "schedule and titles" !in changes) { changes.add("schedule"); changesJa.add("スケジュール") }
                        }
                    } catch (_: Exception) {}
                    if (refreshRoster()) { changes.add("roster"); changesJa.add("ロスター") }
                    if (!scopeFirst && refreshScopeFile()) { changes.add("StarScope file"); changesJa.add("StarScopeファイル") }
                    if (gotDaily || gotSchedule) prefs.edit().putLong("last", now).putInt("ver", BuildConfig.VERSION_CODE).apply()
                    // Pages already drawn keep what they had; a page opened from now on reads the new files.
                    if (!gotDaily && !gotSchedule) bgEnd("data", false, "Schedule check failed: keeping the last copy", "スケジュールの確認に失敗：前回のデータを使用中", false)
                    else if (changes.isEmpty()) bgEnd("data", true, "Schedule, roster and titles up to date", "スケジュール・ロスター・王座は最新です", false)
                    else bgEnd("data", true, "Updated " + changes.joinToString(", ") + ": pages use it as they open", changesJa.joinToString("・") + "を更新：次に開くページから反映", true)
                    bgOn = false
                }
                try { if (BuildConfig.SHOW_POSTERS && (due || !postersChecked)) cacheSchedulePosters() } catch (_: Exception) {}
                postersChecked = true
            } catch (_: Exception) {
            } finally {
                if (bgOn) bgEnd("data", false, null, null, false)
                scheduleRefreshing.set(false)
            }
        }.start()
    }

    // Private builds only: keeps a small copy of the poster for the months that still have events coming up.
    private fun cacheSchedulePosters() {
        val j = org.json.JSONObject(scheduleText())
        val posters = j.optJSONObject("posters") ?: return
        val events = j.optJSONArray("events") ?: return
        val nowMs = System.currentTimeMillis()
        val months = HashSet<String>()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val t = try { java.time.OffsetDateTime.parse(e.optString("start")).toInstant().toEpochMilli() } catch (_: Exception) { 0L }
            // A PPV show keeps its poster until its replay window closes.
            val keepUntil = e.optJSONObject("ppv")?.let { try { java.time.OffsetDateTime.parse(it.optString("replay_end")).toInstant().toEpochMilli() } catch (_: Exception) { 0L } } ?: 0L
            if (t > nowMs || keepUntil > nowMs) months.add(e.optString("poster"))
        }
        val prefs = getSharedPreferences("sched", MODE_PRIVATE)
        for (m in months) {
            val url = posters.optString(m, "")
            if (url.isEmpty()) continue
            val out = java.io.File(filesDir, "poster_" + m.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".jpg")
            if (out.exists() && prefs.getString("poster_$m", "") == url) continue
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
            conn.disconnect()
            if (bmp == null) continue
            val w = 640
            val h = bmp.height * w / bmp.width
            val small = Bitmap.createScaledBitmap(bmp, w, h, true)
            java.io.FileOutputStream(out).use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            prefs.edit().putString("poster_$m", url).apply()
        }
        // Posters of shows that are over are removed, so the folder doesn't grow.
        val keepNames = months.map { "poster_" + it.filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' } + ".jpg" }.toSet()
        filesDir.listFiles()?.forEach { f -> if (f.name.startsWith("poster_") && f.name.endsWith(".jpg") && f.name !in keepNames) f.delete() }
    }

    // The next Stardom show: its JSON object, or null.
    private fun nextScheduledEvent(): org.json.JSONObject? {
        return try {
            val events = org.json.JSONObject(scheduleText()).optJSONArray("events") ?: return null
            val nowMs = System.currentTimeMillis()
            var best: org.json.JSONObject? = null
            var bestT = Long.MAX_VALUE
            for (i in 0 until events.length()) {
                val e = events.getJSONObject(i)
                if (!e.optBoolean("own", true)) continue
                val t = java.time.OffsetDateTime.parse(e.optString("start")).toInstant().toEpochMilli()
                if (t > nowMs && t < bestT) { best = e; bestT = t }
            }
            best
        } catch (_: Exception) { null }
    }

    // A show that has started (within 3 hours of its start) and that the player has not reported finished.
    private fun liveScheduledEvent(): org.json.JSONObject? {
        return try {
            val events = org.json.JSONObject(scheduleText()).optJSONArray("events") ?: return null
            val nowMs = System.currentTimeMillis()
            val endedAt = getSharedPreferences("sched", MODE_PRIVATE).getLong("liveEndedAt", 0L)
            var best: org.json.JSONObject? = null
            var bestT = 0L
            for (i in 0 until events.length()) {
                val e = events.getJSONObject(i)
                if (!e.optBoolean("own", true)) continue
                val t = java.time.OffsetDateTime.parse(e.optString("start")).toInstant().toEpochMilli()
                if (t <= nowMs && nowMs < t + 3L * 3600000L && endedAt < t && t > bestT) { best = e; bestT = t }
            }
            best
        } catch (_: Exception) { null }
    }

    // "Up next" line along the bottom of the page-transition screen. Only the transition overlay shows it
    // (never the launch splash), and only when the next show is within seven days.
    private fun updateTransitionStrip() {
        val liveE = liveScheduledEvent()
        val e = liveE ?: nextScheduledEvent()
        var strip = transitionStrip
        try {
            val startMs = if (e != null) java.time.OffsetDateTime.parse(e.optString("start")).toInstant().toEpochMilli() else 0L
            val leftMs = startMs - System.currentTimeMillis()
            if (e == null || (liveE == null && (leftMs <= 0L || leftMs > 7L * 24L * 3600L * 1000L))) {
                strip?.visibility = View.GONE
                return
            }
            if (strip == null) {
                strip = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setBackgroundColor(0xFF0F1620.toInt())
                    setPadding((24 * density).toInt(), (14 * density).toInt(), (24 * density).toInt(), (14 * density).toInt())
                }
                transitionOverlay.addView(
                    strip,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                )
                transitionStrip = strip
            }
            strip.removeAllViews()
            if (BuildConfig.SHOW_POSTERS) {
                val pf = java.io.File(filesDir, "poster_" + e.optString("poster") + ".jpg")
                if (pf.exists()) {
                    val bmp = BitmapFactory.decodeFile(pf.absolutePath)
                    if (bmp != null) {
                        val iv = ImageView(this)
                        iv.setImageBitmap(bmp)
                        iv.scaleType = ImageView.ScaleType.CENTER_CROP
                        val lp = android.widget.LinearLayout.LayoutParams((56 * density).toInt(), (80 * density).toInt())
                        lp.rightMargin = (18 * density).toInt()
                        strip.addView(iv, lp)
                    }
                }
            }
            val days = leftMs / 86400000L
            val hours = (leftMs % 86400000L) / 3600000L
            val mins = (leftMs % 3600000L) / 60000L
            val left = if (days > 0) "${days}D ${hours}H" else if (hours > 0) "${hours}H ${mins}M" else "${mins}M"
            val zdt = java.time.OffsetDateTime.parse(e.optString("start")).atZoneSameInstant(java.time.ZoneId.systemDefault())
            val when_ = java.time.format.DateTimeFormatter.ofPattern("EEE MMM d · h:mm a z", java.util.Locale.getDefault()).format(zdt)
            val tv = android.widget.TextView(this)
            tv.setTextColor(Color.WHITE)
            if (liveE != null) {
                val head = "● LIVE NOW"
                val sp = android.text.SpannableString(head + "\n" + e.optString("short", e.optString("title")) + "\n" + e.optString("venue"))
                sp.setSpan(android.text.style.ForegroundColorSpan(0xFFFF4D5E.toInt()), 0, head.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, head.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                tv.text = sp
            } else {
                tv.text = "UP NEXT · IN $left\n" + e.optString("short", e.optString("title")) + "\n" + when_ + " · " + e.optString("venue")
            }
            tv.textSize = 16f
            strip.addView(tv)
            strip.visibility = View.VISIBLE
        } catch (_: Exception) {
            strip?.visibility = View.GONE
        }
    }

    private val hideTransitionRunnable = Runnable {
        if (!transitionShowing) return@Runnable
        transitionOverlay.animate()
            .alpha(0f)
            .setDuration(transitionFadeMs)
            .withEndAction {
                transitionOverlay.visibility = View.GONE
                transitionShowing = false
            }
            .start()
    }

    // ---------------------------------------------------------------- page scripts

    private val webAppInterface by lazy { WebAppInterface() }

    inner class WebAppInterface {
        // Error tracking: a script error in a page (errorHookJs). Metrics.kt decides whether it is sent.
        @android.webkit.JavascriptInterface
        fun reportJsError(kind: String, message: String, source: String, line: Int, col: Int, stack: String) {
            try { metrics.jsError(kind, message, source, line, col, stack) } catch (_: Exception) {}
        }

        // Factions page: the list kept in assets/factions.json, and whether faction logos may be shown.
        // Tournament Archives filter bar lists (cities, venues, shows) kept in assets/event_filters.json.
        @android.webkit.JavascriptInterface
        fun eventFiltersJson(): String = try {
            this@MainActivity.assets.open("event_filters.json").bufferedReader().use { it.readText() }
        } catch (_: Exception) { "" }

        @android.webkit.JavascriptInterface
        fun matchTypesJson(): String = this@MainActivity.rosterMatchTypes()

        // English show names (2.78.2, assets/shownames.js): the roster file's "showWords" {"Japanese": "English"}.
        @android.webkit.JavascriptInterface
        fun showWordsJson(): String = this@MainActivity.rosterData()?.optJSONObject("showWords")?.toString() ?: ""

        // English match titles (2.103.0, assets/shownames.js): the roster file's "matchWords" {"Japanese": "English"}.
        @android.webkit.JavascriptInterface
        fun matchWordsJson(): String = this@MainActivity.rosterData()?.optJSONObject("matchWords")?.toString() ?: ""

        // Every build (2.47.0): the match types with the Titles & tournaments group, for the app-drawn wrestler page's tabs.
        @android.webkit.JavascriptInterface
        fun wrestlerTabsJson(): String = this@MainActivity.rosterMatchTypes(true)

        // Private builds: the Titles & tournaments categories (tabs on wrestler and tag team pages, Match type entries).
        @android.webkit.JavascriptInterface
        // The Titles & tournaments categories and single-match searches: every build since 2.47.1 (private only before).
        fun categoriesOn(): Boolean = true

        // Debug panels and sheet logging: private builds only.
        @android.webkit.JavascriptInterface
        fun debugOn(): Boolean = BuildConfig.SHOW_POSTERS

        // Top rated Stardom matches (assets/top_matches.json) for the Matches shelf and the Top Rated page.
        @android.webkit.JavascriptInterface
        fun topMatchesJson(): String = try {
            this@MainActivity.assets.open("top_matches.json").bufferedReader().use { it.readText() }
        } catch (_: Exception) { "" }

        @android.webkit.JavascriptInterface
        fun championshipsJson(): String = try {
            this@MainActivity.assets.open("championships.json").bufferedReader().use { it.readText() }
        } catch (_: Exception) { "" }

        // Championship lineages (assets/lineage/<id>.json) and the belt picture, which only builds with the private branding folder have.
        // 3.6.6: whether a title has a lineage page, the same answer as a non-empty lineageJson without reading, checking
        // and handing over the whole file (the menu asks for each of about 20 titles as it loads).
        @android.webkit.JavascriptInterface
        fun lineageHas(id: String): Boolean = try {
            val clean = id.filter { it.isLetterOrDigit() || it == '_' }
            clean.isNotEmpty() && (this@MainActivity.assetExists("lineage/" + clean + ".json") || run {
                val t = this@MainActivity.dailyData()?.optJSONObject("lineage")?.optJSONObject("titles")?.optJSONObject(clean)
                t != null && (t.optJSONArray("reigns")?.length() ?: 0) > 0 && t.optString("title").isNotEmpty()
            })
        } catch (_: Throwable) { false }

        @android.webkit.JavascriptInterface
        fun lineageJson(id: String): String {
            val clean = id.filter { it.isLetterOrDigit() || it == '_' }
            val bundled = try {
                this@MainActivity.assets.open("lineage/" + clean + ".json").bufferedReader().use { it.readText() }
            } catch (_: Exception) { "" }
            return this@MainActivity.dailyLineage(clean, bundled) ?: bundled
        }

        private val beltCache = java.util.concurrent.ConcurrentHashMap<String, String>()

        // The picture is res/raw/belt_<id> in branding-private/res (git-ignored). Public builds have none and get "".
        @android.webkit.JavascriptInterface
        fun beltDataUri(id: String): String {
            if (!BuildConfig.SHOW_POSTERS) return ""
            val safe = id.filter { it.isLetterOrDigit() }.lowercase()
            if (safe.isEmpty()) return ""
            return beltCache.getOrPut(safe) {
                try {
                    val rid = this@MainActivity.resources.getIdentifier("belt_$safe", "raw", this@MainActivity.packageName)
                    if (rid == 0) "" else {
                        val bytes = this@MainActivity.resources.openRawResource(rid).use { it.readBytes() }
                        val mime = if (bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) "image/jpeg" else "image/png"
                        "data:" + mime + ";base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                    }
                } catch (_: Exception) { "" }
            }
        }

        // Playback heartbeat from assets/keepawake.js, every 10 seconds while a video plays. The screen stays on until
        // 30 seconds after the last one, then the TV's own screensaver (ambient mode) can take over when it is due.
        @android.webkit.JavascriptInterface
        fun stillPlaying() {
            this@MainActivity.runOnUiThread {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                handler.removeCallbacks(screenMaySleep)
                handler.postDelayed(screenMaySleep, 30_000)
            }
        }

        // Video index log (private builds with branding-private/video_index.properties; see docs/VIDEO_INDEX_LOG.md).
        // The page script hands over the record it read; the log address and key stay here, never in the page.
        // A video is sent again only when what was read has changed (or after 30 days), at most 300 sends a day.
        @android.webkit.JavascriptInterface
        fun videoIndexOn(): Boolean = BuildConfig.VIDEO_INDEX_URL.isNotEmpty() && BuildConfig.VIDEO_INDEX_KEY.isNotEmpty()

        @android.webkit.JavascriptInterface
        fun videoIndexPut(json: String) {
            if (!videoIndexOn() || !pageOnSite) return
            val rec = try { org.json.JSONObject(json) } catch (_: Exception) { return }
            val id = rec.optInt("id", 0)
            if (id <= 0 || json.length > 40000) return
            val prefs = this@MainActivity.getSharedPreferences("vix", android.content.Context.MODE_PRIVATE)
            val same = org.json.JSONObject(json).apply { remove("read") }.toString().hashCode()
            val now = System.currentTimeMillis()
            val day = (now / 86400000L).toInt()
            fun status(text: String) {
                val js = "window.__tvVixStatus && window.__tvVixStatus(" + id + "," + org.json.JSONObject.quote(text) + ")"
                this@MainActivity.runOnUiThread { try { webView.evaluateJavascript(js, null) } catch (_: Exception) {} }
            }
            if (prefs.getInt("h_" + id, 0) == same && now - prefs.getLong("t_" + id, 0L) < 30L * 86400000L) {
                // Nothing new on the page, but it was opened again: bring "last seen" up to date (2.72.0), at most every
                // 10 minutes per video, so Recently Watched and Log next see the rewatch.
                if (now - prefs.getLong("s_" + id, 0L) > 600_000L) {
                    prefs.edit().putLong("s_" + id, now).apply()
                    sheetPostQuiet(org.json.JSONObject().put("action", "vi_seen").put("id", id))
                }
                status("already in the log")
                return
            }
            val sentToday = if (prefs.getInt("day", -1) == day) prefs.getInt("count", 0) else 0
            if (sentToday >= 300) { status("not sent: 300 a day reached"); return }
            Thread {
                try {
                    val body = org.json.JSONObject()
                        .put("key", BuildConfig.VIDEO_INDEX_KEY).put("action", "put")
                        .put("app", BuildConfig.VERSION_NAME).put("rec", rec).toString()
                    val c = java.net.URL(BuildConfig.VIDEO_INDEX_URL).openConnection() as java.net.HttpURLConnection
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.instanceFollowRedirects = true
                    c.connectTimeout = 10000
                    c.readTimeout = 20000
                    c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                    c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = c.responseCode
                    val reply = try { (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
                    c.disconnect()
                    val r = try { org.json.JSONObject(reply) } catch (_: Exception) { null }
                    if (r != null && r.optBoolean("ok")) {
                        prefs.edit().putInt("h_" + id, same).putLong("t_" + id, now)
                            .putInt("day", day).putInt("count", sentToday + 1).apply()
                        status(if (r.optBoolean("added")) "sent: added to the log" else "sent: row updated")
                    } else {
                        status("not sent: " + (r?.optString("error") ?: ("HTTP " + code + " " + reply.replace(Regex("(?is)<(script|style).*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(120))))
                    }
                } catch (e: Exception) {
                    status("not sent: " + (e.message ?: e.javaClass.simpleName))
                }
            }.start()
        }

        // Recently Watched from the sheet (2.72.0, assets/recentsheet.js): the newest videos in the "videos" tab.
        @android.webkit.JavascriptInterface
        fun recentSync(reqId: String, payload: String) =
            sheetCall(reqId, payload, setOf("vi_recent"), "__tvRecentReply")

        // Favorites sync (private builds with the log address; see docs/FAVORITES_SYNC.md). The page script asks for one
        // of the three favorites actions; the key is added here and the reply goes back to window.__tvFavSyncReply.
        @android.webkit.JavascriptInterface
        fun favSyncOn(): Boolean = videoIndexOn()

        // A random name for this install, shown in the sheet's "device" column so rows can be told apart.
        @android.webkit.JavascriptInterface
        fun favSyncDevice(): String {
            val prefs = this@MainActivity.getSharedPreferences("vix", android.content.Context.MODE_PRIVATE)
            var d = prefs.getString("device", null)
            if (d == null) { d = "tv-" + java.util.UUID.randomUUID().toString().take(8); prefs.edit().putString("device", d).apply() }
            return d + " " + android.os.Build.MODEL.take(20)
        }

        @android.webkit.JavascriptInterface
        fun favSync(reqId: String, payload: String) =
            sheetCall(reqId, payload, setOf("fav_replace", "fav_put", "fav_since"), "__tvFavSyncReply")

        // Tag team match lists (private builds): a team page reads and saves its 2-on-2 matches in the sheet's
        // "teammatches" tab, so TVs reuse them instead of searching the site again. Replies go to __tvTeamSyncReply.
        @android.webkit.JavascriptInterface
        fun teamSync(reqId: String, payload: String) =
            sheetCall(reqId, payload, setOf("tm_get", "tm_put", "dbg_put"), "__tvTeamSyncReply")

        // Index panel (private builds, assets/indexpanel.js): reads the approved names and saves reviewed matches in the
        // sheet. Replies go to __tvIndexReply. Runs only when the panel is opened; it never calls the video site.
        @android.webkit.JavascriptInterface
        fun indexSync(reqId: String, payload: String) =
            sheetCall(reqId, payload, setOf("vi_lib", "vi_get", "vi_save", "vi_propose", "vi_thumbs", "vi_translate", "vi_show_venue"), "__tvIndexReply")

        // Ask StarScope (3.2.0, your build; assets/askscope.js). askOn: whether the menu shows it. askSync: the question to
        // the sheet's script (vi_ask), which asks Gemini for a query; replies to __tvAskReply. askVoice: the TV's own voice
        // input (the system's speech screen, so the app needs no microphone permission); what was heard goes to
        // window.__tvAskHeard(text, error).
        @android.webkit.JavascriptInterface
        fun askOn(): Boolean = this@MainActivity.askOn()

        @android.webkit.JavascriptInterface
        fun askSync(reqId: String, payload: String) {
            if (!this@MainActivity.askOn()) { pageReply("__tvAskReply", reqId, "{\"ok\":false,\"error\":\"not in this build\"}"); return }
            sheetCall(reqId, payload, setOf("vi_ask"), "__tvAskReply")
        }

        @android.webkit.JavascriptInterface
        fun askVoice(lang: String) {
            this@MainActivity.runOnUiThread { this@MainActivity.startAskVoice(lang) }
        }

        @android.webkit.JavascriptInterface
        fun askVoiceStop() {
            this@MainActivity.runOnUiThread { this@MainActivity.stopAskVoice() }
        }

        // StarScope video cards (private builds, assets/starcards.js): one list from the sheet, replies to __tvStarCardsReply.
        @android.webkit.JavascriptInterface
        fun starCards(reqId: String, payload: String) {
            if (sheetOn()) { sheetCall(reqId, payload, setOf("vi_cards", "vi_suggest"), "__tvStarCardsReply"); return }
            // Other builds (2.76.0): the cards come from the published StarScope file; Log next is sheet-only.
            val action = try { org.json.JSONObject(payload).optString("action") } catch (_: Exception) { "" }
            // 2.132.0: the list is already in the app's list file (scopeSplit); the page reads it from there (native) instead
            // of being sent the whole 9 MB list.
            val out = if (action == "vi_cards" && scopeFilePublic()) org.json.JSONObject().put("ok", true).put("native", true).put("at", scopePrefs().getString("at", "") ?: "").toString()
                else "{\"ok\":false,\"error\":\"not in this build\"}"
            pageReply("__tvStarCardsReply", reqId, out)
        }

        // 2.121.3: the StarScope list is kept in the app's own files instead of the page's storage, which is too small for
        // it (a failed save left every later page on an old copy, or none). The page reads it once when it starts and
        // hands back each updated list; writes go to a temporary file first and are moved into place.
        @android.webkit.JavascriptInterface
        fun scopeListLoad(): String = try {
            synchronized(scopeListLock) { java.io.File(filesDir, "scope_list.json").let { if (it.exists()) it.readText() else "" } }
        } catch (_: Exception) { "" }

        // 2.124.0: background activity for the status pill (assets/bgstatus.js).
        @android.webkit.JavascriptInterface
        fun bgStatusJson(): String = this@MainActivity.bgJson()

        // 2.124.2: a page has put the last finished message on screen. Its time on screen counts from here, not from
        // when the task ended, so a result that comes in before the first page is drawn (the launch check) still shows.
        @android.webkit.JavascriptInterface
        fun bgShown(at: Double): Double = synchronized(this@MainActivity.bgLock) {
            val l = this@MainActivity.bgLast
            if (l != null && l.optLong("at") == at.toLong() && l.optLong("shown") == 0L) l.put("shown", System.currentTimeMillis())
            (l?.optLong("shown") ?: 0L).toDouble()
        }

        // A page reports a finished step worth showing (starcards.js: the StarScope list merged and saved).
        @android.webkit.JavascriptInterface
        fun bgNote(en: String, ja: String, ok: Boolean, changed: Boolean) {
            // The list is merged and saved: that ends the StarScope request still showing as running.
            synchronized(this@MainActivity.bgLock) { this@MainActivity.bgTasks.keys.removeAll { it.startsWith("sheet:vi_cards:") } }
            this@MainActivity.bgEnd("note", ok, en.take(160), ja.take(160), changed)
        }

        @android.webkit.JavascriptInterface
        fun scopeListSave(json: String): Boolean = try {
            synchronized(scopeListLock) {
                val tmp = java.io.File(filesDir, "scope_list.json.tmp"); val f = java.io.File(filesDir, "scope_list.json")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
                java.io.File(filesDir, SCOPE_COMPACT).delete()   // 3.1.0: the compact copy is out of date now; the page writes a new one
            }
            true
        } catch (_: Exception) { false }

        // 3.1.0: the compact copy of the list (assets/scopestore.js): about 45% smaller, so each page reads, receives and
        // unpacks far less (the Fire TV's page process was being ended for low memory). Empty when there is none yet, or
        // when it is older than the full list; the page then reads the full list and writes a new compact copy.
        // 3.6.3: read without the lock: the compact file is only ever replaced whole (written to a temporary file, then
        // renamed), so a page reading it while the index is built gets a complete copy.
        @android.webkit.JavascriptInterface
        fun scopeListLoadC(): String = try {
            val c = java.io.File(filesDir, SCOPE_COMPACT); val f = java.io.File(filesDir, "scope_list.json")
            if (c.exists() && (!f.exists() || c.lastModified() >= f.lastModified())) c.readText() else ""
        } catch (_: Exception) { "" }

        @android.webkit.JavascriptInterface
        fun scopeListSaveC(json: String): Boolean = try {
            synchronized(scopeListLock) { this@MainActivity.writeScopeCompact(json) }
            this@MainActivity.scopeIndexWarm()
            true
        } catch (_: Throwable) { false }

        // 3.4.0 (assets/scopestore.js): the compact list's header (t, s, f, pub, D, XD, TP, A, plus n: how many cards),
        // or "" when the app has no compact list. Then one card ("" when there is none) or several (a JSON object).
        @android.webkit.JavascriptInterface
        // 3.6.2: the header also says how long this call waited for the lock (_w: another thread building or saving the
        // list) and building the index itself (_b, 0 when it was already built), and names one card (_id) for a page
        // that only needs to look at any one.
        // 3.6.3: while the app is building the index (at start, or after a new list), wait for it at most 0.7 s; then
        // answer "" so the page reads the compact list itself (scopeListLoadC, which no longer waits for the lock)
        // instead of sitting out the whole build (4–5 s at start in 3.6.2).
        fun scopeHead(): String = try {
            val t0 = SystemClock.uptimeMillis()
            while (this@MainActivity.scopeIdxWarming.get() > 0 && SystemClock.uptimeMillis() - t0 < 700) Thread.sleep(20)
            if (this@MainActivity.scopeIdxWarming.get() > 0) "" else synchronized(scopeListLock) {
                val waited = SystemClock.uptimeMillis() - t0
                val before = this@MainActivity.scopeIdxBuilds
                if (!this@MainActivity.scopeIndexReady()) "" else {
                    val built = if (this@MainActivity.scopeIdxBuilds != before) this@MainActivity.scopeIdxBuildMs else 0L
                    val idx = this@MainActivity.scopeIdx
                    val one = idx?.keys?.firstOrNull() ?: ""
                    val h = this@MainActivity.scopeIdxHead
                    h.substring(0, h.length - 1) + ",\"n\":" + (idx?.size ?: 0) + ",\"_w\":" + waited + ",\"_b\":" + built +
                        (if (one.isNotEmpty()) ",\"_id\":" + org.json.JSONObject.quote(one) else "") + "}"
                }
            }
        } catch (_: Throwable) { "" }

        @android.webkit.JavascriptInterface
        fun scopeCardJson(id: String): String = try {
            synchronized(scopeListLock) { if (this@MainActivity.scopeIndexReady()) this@MainActivity.scopeCardsRead(listOf(id))[id] ?: "" else "" }
        } catch (_: Throwable) { "" }

        @android.webkit.JavascriptInterface
        fun scopeCards(ids: String): String = try {
            synchronized(scopeListLock) {
                val ok = this@MainActivity.scopeIndexReady()
                if (!ok || this@MainActivity.scopeIdx == null) "" else {
                    val sb = StringBuilder("{"); var first = true
                    val got = this@MainActivity.scopeCardsRead(ids.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                    for ((k, v) in got) {
                        if (!first) sb.append(',')
                        first = false
                        sb.append(org.json.JSONObject.quote(k)).append(':').append(v)
                    }
                    sb.append('}').toString()
                }
            }
        } catch (_: Throwable) { "" }

        // 3.6.5: the ids of the cards that may have these wrestlers or titles (a page then checks each card itself):
        // {"g":[[n,…],…],"tv":[id,…]}: every group (any of its participant numbers) and, when given, any of the titles.
        // A JSON list of ids, or "" when the app can't tell (the page then reads the whole list, as before).
        @android.webkit.JavascriptInterface
        fun scopeIdsWith(q: String): String = try {
            this@MainActivity.scopeWhoWait()
            synchronized(scopeListLock) {
                val o = org.json.JSONObject(q)
                val ga = o.optJSONArray("g") ?: org.json.JSONArray(); val ta = o.optJSONArray("tv") ?: org.json.JSONArray()
                val w = if (this@MainActivity.scopeIndexReady()) this@MainActivity.scopeWhoReady() else null
                if (w == null || (ga.length() == 0 && ta.length() == 0)) "" else {
                    val sets = ArrayList<HashSet<Int>>()
                    val gf = o.optJSONArray("gf")   // 3.6.8: per group, a faction id whose listed cards also count for it
                    for (gi in 0 until ga.length()) {
                        val g = ga.getJSONArray(gi); val one = HashSet<Int>()
                        for (k in 0 until g.length()) { val l = w.person[g.getInt(k)]; if (l != null) for (x in l) one.add(x) }
                        // 3.6.9: a list of names for the faction (its id and its full name), or one
                        val fl = gf?.optJSONArray(gi)
                        val fs = if (fl != null) (0 until fl.length()).map { fl.optString(it) } else listOf(gf?.optString(gi, "") ?: "")
                        for (f in fs) if (f.isNotEmpty()) { val l = w.fa[f]; if (l != null) for (x in l) one.add(x) }
                        for (x in w.always) one.add(x)
                        sets.add(one)
                    }
                    if (ta.length() > 0) {
                        val one = HashSet<Int>()
                        for (k in 0 until ta.length()) { val l = w.tv[ta.getString(k)]; if (l != null) for (x in l) one.add(x) }
                        sets.add(one)
                    }
                    val got = sets[0]
                    for (si in 1 until sets.size) got.retainAll(sets[si])
                    val arr = org.json.JSONArray()
                    for (ord in got) arr.put(w.ids[ord])
                    arr.toString()
                }
            }
        } catch (_: Throwable) { "" }

        // 3.6.8: the participant numbers of every wrestler listed with this faction on some card (JSON list), or "".
        @android.webkit.JavascriptInterface
        fun scopeFaCarriers(id: String): String = try {
            this@MainActivity.scopeWhoWait()
            synchronized(scopeListLock) {
                val w = if (this@MainActivity.scopeIndexReady()) this@MainActivity.scopeWhoReady() else null
                if (w == null) "" else org.json.JSONArray().also { a -> w.carriers[id]?.forEach { a.put(it) } }.toString()
            }
        } catch (_: Throwable) { "" }

        // 3.4.0: small summaries of the list worked out by a page that had the whole list (assets/scopestore.js): each
        // year's last logged date, show-name overrides, the cards of each show and the home page's numbers. Pages that
        // only need these then skip the whole list. The page checks they belong to the current list.
        @android.webkit.JavascriptInterface
        fun scopeExtraLoad(): String = try {
            val f = java.io.File(filesDir, "scope_extra.json"); if (f.exists()) f.readText() else ""
        } catch (_: Exception) { "" }

        @android.webkit.JavascriptInterface
        fun scopeExtraSave(json: String): Boolean = try {
            val tmp = java.io.File(filesDir, "scope_extra.json.tmp"); val f = java.io.File(filesDir, "scope_extra.json")
            tmp.writeText(json)
            if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            true
        } catch (_: Exception) { false }

        // StarScope is readable in this build (2.76.0): yours, from the sheet; any other, once the published file is
        // switched on for public builds.
        @android.webkit.JavascriptInterface
        fun scopeOn(): Boolean = this@MainActivity.scopeReadOn()

        // StarScope complete years (2.97.0, docs/ROSTER.md "StarScope complete years"): years whose shows are all logged, so
        // pages limited to them (Tag League, tournament and title tabs, title histories) read the index instead of searching
        // the site. Your build: [2025, 2026] unless the roster file's "starscope": {"completeYears": [...]} says otherwise.
        // Other builds: none, while StarScope isn't public.
        @android.webkit.JavascriptInterface
        fun scopeCompleteJson(): String = this@MainActivity.scopeCompleteYears()

        // 2.121.2: the roster file's "starscope": {"refresh": "YYYY-MM-DD..."}. When it is newer than this TV's last full
        // StarScope list, assets/starcards.js asks for the whole list once. A sweep edits the sheet's participants and tags
        // without touching the matches' "updated" times, so the TV's quick update never picks those edits up.
        @android.webkit.JavascriptInterface
        fun scopeRefresh(): String = if (this@MainActivity.sheetOn()) (this@MainActivity.rosterData()?.optJSONObject("starscope")?.optString("refresh") ?: "") else ""

        // StarScope on the phone (2.68.0, private builds, assets/scopelink.js): the video page's play / pause / seek notes
        // go to the sheet's playback tab, so a tap on the phone logger can be turned into a place in the video.
        @android.webkit.JavascriptInterface
        fun scopeLink(reqId: String, payload: String) =
            sheetCall(reqId, payload, setOf("pb_put"), "__tvScopeLinkReply")

        // The Wrestlers menu (2.64.0, private builds): every wrestler's status from the sheet, replies to __tvRosterReply.
        @android.webkit.JavascriptInterface
        fun starRoster(reqId: String, payload: String) {
            if (sheetOn()) { sheetCall(reqId, payload, setOf("vi_roster"), "__tvRosterReply"); return }
            // Other builds (2.76.0): Current, Past and Guests from the published StarScope file.
            val r = if (scopeFilePublic()) try { org.json.JSONObject(java.io.File(filesDir, "scope_roster.json").readText()) } catch (_: Exception) { null } else null
            pageReply("__tvRosterReply", reqId, if (r != null) org.json.JSONObject(r.toString()).put("ok", true).toString() else "{\"ok\":false,\"error\":\"not in this build\"}")
        }

        // The panel tells the app when it is up, so Back closes it and the remote's keys all go to it.
        @android.webkit.JavascriptInterface
        fun indexPanel(open: Boolean) { indexPanelOpen = open }

        // One request to the private sheet: only the listed actions, the key added here, the reply handed to `callback`.
        private fun sheetCall(reqId: String, payload: String, allowed: Set<String>, callback: String) {
            fun reply(text: String) {
                val js = "window." + callback + " && window." + callback + "(" + org.json.JSONObject.quote(reqId) + "," + org.json.JSONObject.quote(text) + ")"
                this@MainActivity.runOnUiThread { try { webView.evaluateJavascript(js, null) } catch (_: Exception) {} }
            }
            if (!videoIndexOn()) { reply("{\"ok\":false,\"error\":\"sync is off in this build\"}"); return }
            if (!pageOnSite) { reply("{\"ok\":false,\"error\":\"not on a Stardom World page\"}"); return }
            val body = try { org.json.JSONObject(payload) } catch (_: Exception) { reply("{\"ok\":false,\"error\":\"bad request\"}"); return }
            val action = body.optString("action")
            if (action !in allowed) { reply("{\"ok\":false,\"error\":\"bad action\"}"); return }
            if (payload.length > 2_000_000) { reply("{\"ok\":false,\"error\":\"too big\"}"); return }
            // 2.124.0: the status pill. vi_cards is finished by the page (starcards.js, bgNote) once the list is merged and saved.
            val bgL = bgLabel(action, body)
            val bgId = "sheet:" + action + ":" + reqId
            if (bgL != null) bgBegin(bgId, bgL[0], bgL[1])
            fun bgDone(ok: Boolean) {
                if (bgL == null) return
                if (action == "vi_cards") { if (!ok) bgEnd(bgId, false, "StarScope update failed: keeping the copy on this TV", "StarScopeの更新に失敗：このテレビのデータを使用中", false); return }   // ok: the page's bgNote ends it
                if (ok) bgEnd(bgId, true, bgL[0].replace("Saving", "Saved"), bgL[1].replace("保存中", "保存しました"), false) else bgEnd(bgId, false, null, null, false)
            }
            Thread {
                try {
                    body.put("key", BuildConfig.VIDEO_INDEX_KEY).put("device", favSyncDevice())
                    // Your private build: proposals go straight into the library, no approval step.
                    if (BuildConfig.VIDEO_INDEX_DRYRUN) body.put("owner", true)
                    val c = java.net.URL(BuildConfig.VIDEO_INDEX_URL).openConnection() as java.net.HttpURLConnection
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.instanceFollowRedirects = true
                    c.connectTimeout = 10000
                    c.readTimeout = 30000
                    c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = c.responseCode
                    val text = try { (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "" } catch (_: Exception) { "" }
                    c.disconnect()
                    if (text.trimStart().startsWith("{")) reply(text)
                    else reply(org.json.JSONObject().put("ok", false).put("error", "HTTP " + code + " " + text.replace(Regex("(?is)<(script|style).*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(120)).toString())
                    bgDone(text.trimStart().startsWith("{") && !text.take(300).replace(" ", "").contains("\"ok\":false"))
                } catch (e: Exception) {
                    reply(org.json.JSONObject().put("ok", false).put("error", e.message ?: e.javaClass.simpleName).toString())
                    bgDone(false)
                }
            }.start()
        }

        // Tag Teams settings (assets/tag_teams.json): eras, faction-only pair names, site spellings, extra teams.
        // The bundled file merged with the downloaded roster file (rosterTagTeams).
        @android.webkit.JavascriptInterface
        fun tagTeamsJson(): String = this@MainActivity.rosterTagTeams()

        // The bundled past-wrestlers list merged with the downloaded roster file (rosterPast).
        @android.webkit.JavascriptInterface
        fun pastWrestlersJson(): String = this@MainActivity.rosterPast()

        // Schedule list (downloaded copy if present, else the bundled one), and the private-build poster as a data address.
        @android.webkit.JavascriptInterface
        fun scheduleJson(): String = this@MainActivity.scheduleText()

        @android.webkit.JavascriptInterface
        fun showPosters(): Boolean = BuildConfig.SHOW_POSTERS

        // The live show's time is moving again after it was taken for over.
        @android.webkit.JavascriptInterface
        fun liveResumed() {
            this@MainActivity.getSharedPreferences("sched", MODE_PRIVATE).edit().putLong("liveEndedAt", 0L).apply()
        }

        // The small QR code library, loaded only when the "Buy on your phone" screen opens.
        @android.webkit.JavascriptInterface
        fun assetJs(name: String): String = if (name == "qrcode.js") this@MainActivity.assetText("qrcode.js") else ""

        // A button on a Stagecrowd page (its "Back to top" after registering) that should return to the show.
        @android.webkit.JavascriptInterface
        fun ppvLeave() {
            this@MainActivity.runOnUiThread { if (isPpvFlow(webView.url)) leavePpv() }
        }

        // A real OK key press into the page, so the page's own "Full screen" button is allowed to go full screen
        // (browsers refuse it without a key press); only on Stagecrowd pages.
        // Account > Anonymous usage stats (Metrics.kt): "on", "off", or "" when this build has no PostHog key (entry hidden).
        @android.webkit.JavascriptInterface
        fun metricsState(): String = if (!metrics.configured) "" else if (metrics.enabled) "on" else "off"

        // Switches it and returns the new state.
        @android.webkit.JavascriptInterface
        fun setMetricsOn(on: Boolean): String {
            metrics.setOn(on)
            return metricsState()
        }

        // The account menu's "Instructions" link: the first-run guide again, from the language step.
        @android.webkit.JavascriptInterface
        fun showGuide() {
            this@MainActivity.runOnUiThread { showGuideFromMenu() }
        }

        @android.webkit.JavascriptInterface
        fun ppvPressOk() {
            this@MainActivity.runOnUiThread {
                if (!isPpvFlow(webView.url)) return@runOnUiThread
                val t = android.os.SystemClock.uptimeMillis()
                webView.dispatchKeyEvent(android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER, 0))
                webView.dispatchKeyEvent(android.view.KeyEvent(t, t + 40, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_CENTER, 0))
            }
        }

        // The PPV player has really been playing (more than 5 seconds): the show is owned. Remember which show it is,
        // and the address that played, so My Favorites can show it and the details page can open it.
        @android.webkit.JavascriptInterface
        fun ppvPlayed(href: String) {
            try {
                val m = Regex("/(plan_player|live_player)/(\\d+)").find(href) ?: return
                val pid = m.groupValues[2]
                val now = System.currentTimeMillis()
                val evs = org.json.JSONObject(this@MainActivity.scheduleText()).optJSONArray("events") ?: return
                var hit = ""
                var cur = ""
                var curN = 0
                for (i in 0 until evs.length()) {
                    val e = evs.getJSONObject(i)
                    val p = e.optJSONObject("ppv") ?: continue
                    if (p.optString("watch_url").endsWith("/" + pid)) { hit = e.optString("id"); break }
                    val st = try { java.time.OffsetDateTime.parse(e.optString("start")).toInstant().toEpochMilli() } catch (_: Exception) { 0L }
                    val en = try { java.time.OffsetDateTime.parse(p.optString("replay_end")).toInstant().toEpochMilli() } catch (_: Exception) { st + 14L * 86400000L }
                    if (st in 1L..(now + 3600000L) && now < en) { cur = e.optString("id"); curN++ }
                }
                if (hit.isEmpty() && curN == 1) hit = cur   // the one PPV that is on now
                if (hit.isEmpty()) return
                val prefs = this@MainActivity.getSharedPreferences("sched", MODE_PRIVATE)
                val o = org.json.JSONObject(prefs.getString("ppvOwned", "{}") ?: "{}")
                o.put(hit, org.json.JSONObject().put("t", now).put("url", href))
                prefs.edit().putString("ppvOwned", o.toString()).apply()
            } catch (_: Exception) {}
        }

        // The PPV shows this TV has played: { eventId: { t: when first played, url: the address that played } }.
        @android.webkit.JavascriptInterface
        fun ppvOwnedJson(): String =
            this@MainActivity.getSharedPreferences("sched", MODE_PRIVATE).getString("ppvOwned", "{}") ?: "{}"

        // Favorites sync (private builds): the owned PPVs from the other TVs. Replaces the list with the synced one;
        // each entry must be { eventId: { t, url } } with a Stagecrowd player address.
        @android.webkit.JavascriptInterface
        fun ppvOwnedSet(json: String) {
            if (!videoIndexOn()) return
            try {
                val o = org.json.JSONObject(json)
                val clean = org.json.JSONObject()
                val ks = o.keys()
                while (ks.hasNext()) {
                    val k = ks.next()
                    val v = o.optJSONObject(k) ?: continue
                    val url = v.optString("url")
                    if (k.length > 80 || !Regex("/(plan_player|live_player)/\\d+").containsMatchIn(url)) continue
                    clean.put(k, org.json.JSONObject().put("t", v.optLong("t")).put("url", url))
                }
                this@MainActivity.getSharedPreferences("sched", MODE_PRIVATE).edit().putString("ppvOwned", clean.toString()).apply()
            } catch (_: Exception) {}
        }

        // The live show's player reported finish: the "up next" screen stops saying LIVE NOW.
        @android.webkit.JavascriptInterface
        fun liveEnded() {
            this@MainActivity.getSharedPreferences("sched", MODE_PRIVATE).edit().putLong("liveEndedAt", System.currentTimeMillis()).apply()
        }

        @android.webkit.JavascriptInterface
        fun posterDataUrl(month: String): String {
            if (!BuildConfig.SHOW_POSTERS) return ""
            return try {
                // 3.6.4: an address the app answers (picResponse) instead of the whole picture as text
                val m = month.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                val f = java.io.File(this@MainActivity.filesDir, "poster_$m.jpg")
                if (m.isEmpty()) ""
                else if (f.exists()) "/__tvpic/f/poster_$m.jpg?v=" + f.lastModified()
                else if (this@MainActivity.assetExists("posters/$m.jpg")) "/__tvpic/a/posters/$m.jpg?v=" + BuildConfig.VERSION_CODE
                // A poster that ships inside the app (PPV shows, whose pages aren't on the schedule site).
                else ""
            } catch (_: Exception) { "" }
        }

        @android.webkit.JavascriptInterface
        fun appVersion(): String = try {
            this@MainActivity.packageManager.getPackageInfo(this@MainActivity.packageName, 0).versionName ?: ""
        } catch (_: Exception) { "" }

        // Link checks for the Eras page from the daily file ("eras.counts": search words -> videos found), or "".
        @android.webkit.JavascriptInterface
        fun erasChecks(): String = try {
            this@MainActivity.dailyData()?.optJSONObject("eras")?.optJSONObject("counts")?.toString() ?: ""
        } catch (_: Exception) { "" }

        // What the daily job saw on page 1 of each checked search: { key: { full, newest, oldest } } (may be empty).
        @android.webkit.JavascriptInterface
        fun erasInfo(): String = try {
            this@MainActivity.dailyData()?.optJSONObject("eras")?.optJSONObject("info")?.toString() ?: ""
        } catch (_: Exception) { "" }

        // Eras page content (assets/eras.json).
        @android.webkit.JavascriptInterface
        fun erasJson(): String = try {
            this@MainActivity.assets.open("eras.json").bufferedReader().use { it.readText() }
        } catch (_: Exception) { "" }

        // The bundled factions list merged with the downloaded roster file (rosterFactions). Current Wrestlers is built
        // from it, so a member change there reaches the menu, the filter bar and the wrestler pages too.
        @android.webkit.JavascriptInterface
        fun factionsJson(): String = this@MainActivity.rosterFactions()

        // A faction's logo from the private branding folder (res/drawable-nodpi/faction_logo_<id>.png, with
        // "-" written as "_"), as an address the app serves (3.6.4; a data address before). Empty when the build doesn't have it: the page shows text.
        @android.webkit.JavascriptInterface
        fun factionLogo(id: String): String {
            return try {
                val resId = this@MainActivity.resources.getIdentifier(
                    "faction_logo_" + id.replace('-', '_'), "drawable", this@MainActivity.packageName
                )
                if (resId == 0) return ""
                this@MainActivity.picRes(resId)
            } catch (_: Exception) { "" }
        }

        // A wrestler's photo from the private branding folder, as an address the app serves (3.6.4): the copy made by
        // scripts/make_wrestler_spots.py (res/drawable-nodpi/wspot_<name>.jpg, 480 x 720), else an original
        // (wrestler_<name>.jpg or .png) still in that folder. <name> is lower case, anything that is not a letter or
        // digit written as "_". Private builds only; empty when there is none: the page shows initials.
        // Used by the wrestler page, tag teams, My Favorites and the menu's Wrestlers spotlight (2.35.1).
        @android.webkit.JavascriptInterface
        fun wrestlerPhoto(name: String): String {
            if (!BuildConfig.SHOW_POSTERS) return ""
            return try {
                val res = this@MainActivity.resources
                val pkg = this@MainActivity.packageName
                // 3.0.1: a name she was also billed under ("Kairi Hojo") finds her picture (past_wrestlers.json "aka").
                var resId = 0
                for (n in this@MainActivity.photoNames(name)) {
                    val slug = n.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                    if (slug.isEmpty()) continue
                    resId = res.getIdentifier("wspot_" + slug, "drawable", pkg)
                    if (resId == 0) resId = res.getIdentifier("wrestler_" + slug, "drawable", pkg)
                    if (resId != 0) break
                }
                if (resId == 0) return ""
                this@MainActivity.picRes(resId)
            } catch (_: Exception) { "" }
        }

        // The transparent cut-out of a wrestler (wcut_<name>.png, 2.46.0), empty when there is none.
        @android.webkit.JavascriptInterface
        fun wrestlerCutout(name: String): String {
            if (!BuildConfig.SHOW_POSTERS) return ""
            return try {
                val res = this@MainActivity.resources
                var resId = 0
                for (n in this@MainActivity.photoNames(name)) {
                    val slug = n.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                    if (slug.isEmpty()) continue
                    resId = res.getIdentifier("wcut_" + slug, "drawable", this@MainActivity.packageName)
                    if (resId != 0) break
                }
                if (resId == 0) return ""
                this@MainActivity.picRes(resId)
            } catch (_: Exception) { "" }
        }

        // The star field behind the spotlight (assets/spot_stars.jpg).
        @android.webkit.JavascriptInterface
        fun spotStars(): String {
            if (!BuildConfig.SHOW_POSTERS) return ""
            return try {
                if (this@MainActivity.assetExists("spot_stars.jpg")) "/__tvpic/a/spot_stars.jpg?v=" + BuildConfig.VERSION_CODE else ""
            } catch (_: Exception) { "" }
        }

        // The menu's Wrestlers spotlight (assets/wrspot.js): the same photo.
        @android.webkit.JavascriptInterface
        fun wrestlerSpot(name: String): String = wrestlerPhoto(name)

        // In-page control bar: the page asks for labels and sends button presses here.
        // Icons for the in-page bars (assets/baricons.js draws them): what each button shows right now.
        @android.webkit.JavascriptInterface
        fun barIcons(statusJson: String): String {
            val j = try { if (statusJson.isEmpty()) null else org.json.JSONObject(statusJson) } catch (_: Exception) { null }
            val o = org.json.JSONObject()
            for (id in barIdList()) { val b = barIcon(id, j); o.put(id, org.json.JSONObject().put("k", b.k).put("t", b.t).put("on", b.on).put("off", b.off)) }
            return o.toString()
        }

        @android.webkit.JavascriptInterface
        fun barIds(): String = org.json.JSONArray(barIdList().filter { it !in BAR_FULLSCREEN_ONLY } + (if (PLAYER_TELESCOPE && videoIndexOn()) listOf("index") else emptyList())).toString()

        @android.webkit.JavascriptInterface
        fun barLabels(statusJson: String): String {
            val j = try { if (statusJson.isEmpty()) null else org.json.JSONObject(statusJson) } catch (_: Exception) { null }
            if (j != null && ccMode == 0 && j.optString("cc", "Off") != "Off") ccMode = 3
            val o = org.json.JSONObject()
            for (id in barIdList()) o.put(id, barLabel(id, j))
            o.put("index", barLabel("index", j))
            return o.toString()
        }

        // Up / Down on the -/+ buttons: change the skip size, answer with the sizes and the chosen one.
        @android.webkit.JavascriptInterface
        fun skipStep(dir: Int): String {
            this@MainActivity.skipStep(dir)
            return this@MainActivity.skipInfoJson()
        }

        @android.webkit.JavascriptInterface
        fun skipInfo(): String = this@MainActivity.skipInfoJson()

        // StarScope bell (2.65.0, private builds): Up / Down on the bell picks Off, Skip entrances or Bell to bell.
        @android.webkit.JavascriptInterface
        fun bellStep(dir: Int): String {
            this@MainActivity.bellStep(dir)
            handler.post { fsRepaintBell() }
            return this@MainActivity.bellInfoJson()
        }

        @android.webkit.JavascriptInterface
        fun bellInfo(): String = this@MainActivity.bellInfoJson()

        // The StarScope card on the video (assets/scopeplayer.js): the match at the start, Up next at the end mark.
        // An empty string puts it away.
        @android.webkit.JavascriptInterface
        fun scopeCard(json: String) {
            handler.post { this@MainActivity.showScopeCard(json) }
        }

        @android.webkit.JavascriptInterface
        fun barAction(id: String) {
            handler.post { this@MainActivity.barAction(id) }
        }

        // The first screenful of the page is ready (assets/pageready.js): the transition screen can lift (2.70.0).
        // A real site page reports its style sheets and its page translator (assets/shelllearn.js), for the app page shell.
        @android.webkit.JavascriptInterface
        fun shellLearn(json: String) {
            if (!pageOnSite || json.length > 20000) return
            try {
                val o = org.json.JSONObject(json)
                val prefs = this@MainActivity.getSharedPreferences("shell", android.content.Context.MODE_PRIVATE)
                if (applyShellInfo(o) && prefs.getString("site", "") != json) prefs.edit().putString("site", json).apply()
            } catch (_: Exception) {}
        }

        @android.webkit.JavascriptInterface
        fun appPageDrawn(seq: Int) {
            handler.post { onAppPageDrawn(seq) }
        }

        @android.webkit.JavascriptInterface
        fun pageReady(seq: Int) {
            this@MainActivity.scopeWhoGo.countDown()   // 3.6.10: the lookup may be built now
            handler.post { onTransitionReady(seq) }
        }

        // 3.1.0: the page's timings and memory (assets/pageready.js), sent with the usage stats as "page_ready".
        @android.webkit.JavascriptInterface
        fun pagePerf(seq: Int, json: String) {
            if (json.length > 2000) return
            handler.post { if (seq == navSeq) metrics.pagePerf(json, isAppDrawnUrl(lastNavigatedUrl)) }
        }

        @android.webkit.JavascriptInterface
        fun onPageFullyLoaded() {
            handler.post {
                requestSplashFinish()
            }
        }

        @android.webkit.JavascriptInterface
        fun reportAuth(loggedOut: Boolean, path: String) {
            handler.post { onAuthReported(loggedOut, path) }
        }

        // The login page has been restyled and is ready to be shown (or the page is not a login page).
        @android.webkit.JavascriptInterface
        fun loginPageReady(show: Boolean) {
            handler.post {
                if (show) {
                    if (!onboardingShowing) showLoginLogo(awaitingLogin)
                } else {
                    showLoginLogo(false)
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun browseWithoutLogin() {
            handler.post { exitGuideToSite() }
        }

        @android.webkit.JavascriptInterface
        fun useNativePicker(): Boolean = isFireTv()

        @android.webkit.JavascriptInterface
        fun pickSection(labelsJson: String) {
            handler.post { showSectionPicker(labelsJson, "__tvPickSection", "#tv-section-select") }
        }

        @android.webkit.JavascriptInterface
        fun pickAccountItem(labelsJson: String) {
            handler.post { showSectionPicker(labelsJson, "__tvPickAccount", "[data-tv-acct] .box-dropdown-key, [data-tv-acct] a, [data-tv-acct] button") }
        }

        @android.webkit.JavascriptInterface
        fun setSideMenuOpen(open: Boolean) {
            sideMenuOpen = open
        }

        // Translates one short title (a Home row name) to English once; the page keeps the answer.
        @android.webkit.JavascriptInterface
        fun translateTitle(text: String) {
            if (!BuildConfig.ENABLE_CC_TRANSLATE) return   // private builds only; a public build keeps the site's wording
            val ua = webView.settings.userAgentString
            Thread {
                val out = ccTranslate(text, "en", ua)
                if (out != null) {
                    handler.post {
                        webView.evaluateJavascript(
                            "window.__tvTitleXlat&&window.__tvTitleXlat(" + org.json.JSONObject.quote(text) + "," + org.json.JSONObject.quote(out) + ");",
                            null
                        )
                    }
                }
            }.start()
        }

        @android.webkit.JavascriptInterface
        fun toggleLanguage(targetLang: String) {
            handler.post {
                applyLanguage(targetLang)
                webView.reload()
            }
        }

        @android.webkit.JavascriptInterface
        fun setPlayerFocused(focused: Boolean) {
            if (focused && !playerFocused) playerCtrlPos = 0
            playerFocused = focused
            handler.post {
                if (focused) armControlsIdleTimer() else handler.removeCallbacks(hideControlsRunnable)
            }
        }

        @android.webkit.JavascriptInterface
        fun exitFullScreen() {
            handler.post {
                if (customView != null) hideCustomView()
                webView.evaluateJavascript(
                    "(function(){ try { if (document.webkitExitFullscreen) document.webkitExitFullscreen(); else if (document.exitFullscreen) document.exitFullscreen(); } catch(e) {} })()",
                    null
                )
            }
        }

        @android.webkit.JavascriptInterface
        fun logDebug(msg: String) {
            handler.post {
                val shown = if (!isJa) msg else when (msg) {
                    "Favorites API not available" -> "お気に入り機能は利用できません"
                    "Please log in on Stardom World to sync favorites" -> "お気に入りを同期するには Stardom World にログインしてください"
                    "Removed from Favorites" -> "お気に入りから削除しました"
                    "♥ Added to Favorites!" -> "♥ お気に入りに追加しました"
                    else -> msg
                }
                Toast.makeText(this@MainActivity, shown, Toast.LENGTH_SHORT).show()
            }
        }

        @android.webkit.JavascriptInterface
        fun triggerFullScreen() {
            handler.post {
                if (customView != null) return@post

                // Dispatch synthetic touch gesture onto player area to satisfy WebKit user gesture requirement
                val now = SystemClock.uptimeMillis()
                val centerX = webView.width / 2f
                val centerY = webView.height * 0.35f

                val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, centerX, centerY, 0)
                val up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, centerX, centerY, 0)
                webView.dispatchTouchEvent(down)
                webView.dispatchTouchEvent(up)
                down.recycle()
                up.recycle()

                handler.postDelayed({
                    webView.evaluateJavascript(
                        "(function(){ var iframe=document.querySelector('iframe[src*=\\'vimeo.com\\']'); if(iframe && typeof Vimeo!=='undefined' && Vimeo.Player){ var p=new Vimeo.Player(iframe); p.requestFullscreen().catch(function(){ if(iframe.webkitRequestFullscreen) iframe.webkitRequestFullscreen(); }); } else { var v=document.querySelector('video')||document.querySelector('iframe'); if(v && v.webkitRequestFullscreen) v.webkitRequestFullscreen(); } })()",
                        null
                    )
                }, 100)
            }
        }
    }

    private val pageFullyLoadedJs = """
        (function(){
          if (window.__tvFullyLoadedNotified) return;

          function preloadThumbnails(callback) {
            var bgEls = document.querySelectorAll('.content-thumbnail-box-inner, [style*="background-image"]');
            var imgEls = document.querySelectorAll('img');
            var urls = [];

            bgEls.forEach(function(el) {
              var bg = el.style.backgroundImage || getComputedStyle(el).backgroundImage;
              var m = bg.match(/url\(['"]?(.*?)['"]?\)/);
              if (m && m[1] && m[1].indexOf('data:') === -1) {
                urls.push(m[1]);
              }
            });

            imgEls.forEach(function(img) {
              if (img.src && img.src.indexOf('data:') === -1) {
                urls.push(img.src);
              }
            });

            if (urls.length === 0) {
              callback();
              return;
            }

            var loadedCount = 0;
            var total = urls.length;
            var done = false;

            function doneOne() {
              if (done) return;
              loadedCount++;
              if (loadedCount >= total) {
                done = true;
                callback();
              }
            }

            urls.forEach(function(u) {
              var img = new Image();
              img.onload = doneOne;
              img.onerror = doneOne;
              img.src = u;
              if (img.complete) doneOne();
            });

            setTimeout(function() {
              if (!done) {
                done = true;
                callback();
              }
            }, 2500);
          }

          function checkFullyReady() {
            if (window.__tvFullyLoadedNotified) return;

            var isLoaded = document.readyState === 'complete';
            var hasStyle = !!document.getElementById('tv-app-style');
            var translateDone = true;

            var sel = document.querySelector('select.goog-te-combo');
            if (sel && sel.options.length > 1) {
              translateDone = (sel.value === 'en');
            }

            if (isLoaded && hasStyle && translateDone) {
              window.__tvFullyLoadedNotified = true;
              preloadThumbnails(function() {
                if (window.AndroidHost && typeof window.AndroidHost.onPageFullyLoaded === 'function') {
                  window.AndroidHost.onPageFullyLoaded();
                }
              });
            }
          }

          if (document.readyState === 'complete') {
            checkFullyReady();
          } else {
            window.addEventListener('load', checkFullyReady);
          }

          var readyCheckTimer = setInterval(checkFullyReady, 250);
          setTimeout(function() {
            clearInterval(readyCheckTimer);
            if (!window.__tvFullyLoadedNotified && window.AndroidHost) {
              window.__tvFullyLoadedNotified = true;
              window.AndroidHost.onPageFullyLoaded();
            }
          }, 6000);
        })();
    """.trimIndent()

    private val autoFullScreenJs = """
        (function(){
          if (window.__tvAutoFullScreenAttached) return;
          window.__tvAutoFullScreenAttached = true;

          function tvLog(msg) {}

          var fsTimer = null;

          // The set order card (assets/setcard.js) can ask for a longer wait (__tvFsDelay) or none at all
          // (__tvFsHold, its Stay here button); __tvFsAt tells it when full screen is due.
          function scheduleFullScreenIn5Sec() {
            if (fsTimer || window.__tvFsHold) return;
            var delay = window.__tvFsDelay || 5000;
            window.__tvFsAt = Date.now() + delay;
            fsTimer = setTimeout(function() {
              if (window.__tvFsHold) return;
              if (window.__tvSetCardClose) window.__tvSetCardClose();
              if (window.AndroidHost && typeof window.AndroidHost.triggerFullScreen === 'function') {
                window.AndroidHost.triggerFullScreen();
              }
            }, delay);
          }
          window.__tvFsCancel = function() {
            window.__tvFsHold = true;
            if (fsTimer) { clearTimeout(fsTimer); fsTimer = null; }
            window.__tvFsAt = 0;
          };

          function monitorPlayback() {
            var vList = document.querySelectorAll('video');
            vList.forEach(function(v) {
              if (!v.__tvPlayListenerAttached) {
                v.__tvPlayListenerAttached = true;
                v.addEventListener('play', scheduleFullScreenIn5Sec);
                v.addEventListener('playing', scheduleFullScreenIn5Sec);
              }
              if (!v.paused && !fsTimer) {
                scheduleFullScreenIn5Sec();
              }
            });

            var vimeoIframes = document.querySelectorAll('iframe[src*="vimeo.com"]');
            vimeoIframes.forEach(function(iframe) {
              iframe.setAttribute('allow', 'autoplay; fullscreen');
              iframe.setAttribute('allowfullscreen', 'true');
              if (!iframe.__tvInitSent && iframe.contentWindow) {
                iframe.__tvInitSent = true;
                tvLog("Vimeo iframe found & initialized!");
                try {
                  iframe.contentWindow.postMessage('{"method":"addEventListener", "value":"play"}', '*');
                  iframe.contentWindow.postMessage('{"method":"play"}', '*');
                } catch(e) {}
              }
            });
          }

          window.addEventListener('message', function(ev) {
            try {
              var data = typeof ev.data === 'string' ? JSON.parse(ev.data) : ev.data;
              // Only once the picture is really moving: a bare "play" can arrive while the video is still loading.
              if (data && ((data.event === 'timeupdate' && data.data && data.data.seconds > 0.5) || data.event === 'playing')) {
                scheduleFullScreenIn5Sec();
              }
            } catch(e) {}
          });

          setInterval(monitorPlayback, 1000);
        })();
    """.trimIndent()


    // Lets the D-pad escape the cross-origin video player (Vimeo iframe). The page cannot see keys
    // pressed inside the iframe, so the page only reports "player has focus" to Android, and
    // dispatchKeyEvent then handles Up/Down/Left/Right itself while that flag is set.
    private val playerNavJs = """
        (function(){
          if (window.__tvPlayerNavAttached) return;
          window.__tvPlayerNavAttached = true;

          var last = false;
          function check() {
            var ae = document.activeElement;
            var inPlayer = !!(ae && ae.tagName === 'IFRAME' && /vimeo|player/.test(ae.src || ''));
            if (inPlayer !== last) {
              last = inPlayer;
              try { window.AndroidHost.setPlayerFocused(inPlayer); } catch (e) {}
            }
          }
          setInterval(function() { if (!document.hidden) check(); }, 150);   // 2.74.0: not while in the background
          window.addEventListener('blur', check);
          window.addEventListener('focus', check);

          window.__tvLeavePlayer = function(dir) {
            var iframe = document.querySelector('iframe[src*="vimeo.com"], iframe[src*="player"]');
            var target = null;
            if (dir === 'down') {
              var cards = Array.from(document.querySelectorAll('a.tv-card, a.tv-thumbnail-link, .content-list-item a[href*="/contents/"], .content-list-item a[href*="/set/"]')).filter(function(a) {
                if (a.closest('.slick-cloned')) return false;
                var r = a.getBoundingClientRect();
                if (r.width === 0 && r.height === 0) return false;
                return !iframe || (iframe.compareDocumentPosition(a) & Node.DOCUMENT_POSITION_FOLLOWING);
              });
              target = cards[0] || null;
            }
            // Up has nowhere to go above the player (the menu is the edge tab, opened with Left from the
            // related videos), and a missing target must never leave focus nowhere: stay in the player.
            if (!target) {
              try { window.AndroidHost.setPlayerFocused(true); } catch (e) {}
              return false;
            }
            try { if (document.activeElement) document.activeElement.blur(); } catch (e) {}
            target.focus();
            target.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
            last = false;
            try { window.AndroidHost.setPlayerFocused(false); } catch (e) {}
            return true;
          };
        })();
    """.trimIndent()

    // When the current video ends: play the next video in the (chronological) carousel under the
    // player, or leave fullscreen and stay on the contents page when the list is finished.
    // A year's page (2.101.0): the site's year category, except for a StarScope complete year (your build, see
    // AndroidHost.scopeCompleteJson), which opens StarScope's Shows for that year: every show as a poster card.
    private val yearUrlJs = """
        (function(){
          if (window.__tvYearUrl) return;
          var CY = null;
          window.__tvYearUrl = function(y) {
            y = String(y);
            if (CY === null) { CY = []; try { CY = (JSON.parse(window.AndroidHost && AndroidHost.scopeCompleteJson ? AndroidHost.scopeCompleteJson() : '[]') || []).map(String); } catch (e) { CY = []; } }
            if (CY.indexOf(y) >= 0) return '/mypage?tvscope=shows&sh=1&sy=' + y;   // 2.129.0: the Shows page, not StarScope's
            return '/contents/category/' + (y === '2020' ? '_2020' : y);
          };
        })();
    """

    private val autoNextJs = """
        (function(){
          if (window.__tvAutoNextAttached) return;
          window.__tvAutoNextAttached = true;

          function pathOf(h) {
            try { return new URL(h, location.href).pathname.replace(/\/+$/, ''); } catch (e) { return ''; }
          }
          function idOf(h) {
            var m = pathOf(h).match(/(\d+)$/);
            return m ? m[1] : pathOf(h);
          }

          // Ordered hrefs of the first carousel under the player (already reversed to chronological)
          function carouselList() {
            var carousels = document.querySelectorAll('.content-list.js-list-slide, .js-list-slide');
            if (!carousels.length) return [];
            var items = Array.from(carousels[0].querySelectorAll('.content-list-item, .sub-category-list-item')).filter(function(el) {
              return !el.classList.contains('slick-cloned') && !el.closest('.slick-cloned');
            });
            var out = [];
            items.forEach(function(it) {
              var a = it.querySelector('a[href*="/contents/"], a[href*="/set/"]');
              if (a && a.href && out.indexOf(a.href) === -1) out.push(a.href);
            });
            return out;
          }

          function indexIn(list, href) {
            var id = idOf(href);
            for (var i = 0; i < list.length; i++) {
              if (idOf(list[i]) === id) return i;
            }
            return -1;
          }

          // The live show's player reports play: remember it, so the home card can say LIVE instead of STARTING
          function liveConfirm() {
            try {
              var m = location.pathname.match(/\/contents\/(\d+)/);
              var id = localStorage.getItem('tvLiveCardV1');
              if (m && id && id === m[1]) localStorage.setItem('tvLiveConfirmV1', JSON.stringify({ id: id, t: Date.now() }));
            } catch (e) {}
          }

          // The live show's player reports finish (20+ minutes after it was seen playing): remember the show is over
          function liveEnd() {
            try {
              var m = location.pathname.match(/\/contents\/(\d+)/);
              var id = localStorage.getItem('tvLiveCardV1');
              var c = JSON.parse(localStorage.getItem('tvLiveConfirmV1') || 'null');
              if (m && id && id === m[1] && c && c.id === id && Date.now() - c.t > 20 * 60000) {
                localStorage.setItem('tvLiveEndV1', JSON.stringify({ id: id, t: Date.now() }));
                if (window.AndroidHost && window.AndroidHost.liveEnded) window.AndroidHost.liveEnded();
              }
            } catch (e) {}
          }

          // The live player sends no end event when the broadcast stops, only the playback time stops moving.
          // On the live show's own page: no time update for 90 s while not paused means the broadcast is over.
          function liveWatching() {
            try {
              var m = location.pathname.match(/\/contents\/(\d+)/);
              var id = localStorage.getItem('tvLiveCardV1');
              return !!(m && id && id === m[1]);
            } catch (e) { return false; }
          }
          function liveStallCheck() {
            if (!window.__tvTU || window.__tvPaused || window.__tvStallEnded || !liveWatching()) return;
            if (Date.now() - window.__tvTU > 90000) {
              liveEnd();
              try { if (localStorage.getItem('tvLiveEndV1')) window.__tvStallEnded = true; } catch (e) {}
            }
          }
          function liveTimeSeen() {
            window.__tvTU = Date.now();
            if (window.__tvStallEnded) {   // the time is moving again: it was only a stall
              window.__tvStallEnded = false;
              try { localStorage.removeItem('tvLiveEndV1'); if (window.AndroidHost && window.AndroidHost.liveResumed) window.AndroidHost.liveResumed(); } catch (e) {}
            }
          }

          // The videos before and after this one, from the list already on the page (nothing is fetched), so the bar's
          // Previous and Next buttons can grey out at once. Same list as the automatic next video below.
          function neighbors() {
            // 2.100.0: a 2026 video goes by its show's card in StarScope (assets/scopeplayer.js), however it was opened
            var so = null;
            try { so = window.__tvScopeOrder ? window.__tvScopeOrder() : null; } catch (e) { so = null; }
            if (so && so.length) { var qp = indexIn(so, location.href); if (qp >= 0) return { list: so, prev: qp > 0 ? so[qp - 1] : '', next: so[qp + 1] || '' }; }
            var list = carouselList(), pos = indexIn(list, location.href);
            if (pos < 0) {
              var stored = null;
              try { stored = JSON.parse(sessionStorage.getItem('tvAutoNextList') || 'null'); } catch (e) {}
              if (stored && stored.length) { var sp = indexIn(stored, location.href); if (sp >= 0) { list = stored; pos = sp; } }
            }
            return { list: list, prev: pos > 0 ? list[pos - 1] : '', next: pos >= 0 ? (list[pos + 1] || '') : '' };
          }
          window.__tvNeighbors = function() { var n = neighbors(); return { prev: !!n.prev, next: !!n.next }; };
          window.__tvNextHref = function() { return neighbors().next || ''; };   // for StarScope's Up next
          window.__tvGoNeighbor = function(dir) {
            var n = neighbors(), to = dir < 0 ? n.prev : n.next;
            if (!to) return false;
            try { sessionStorage.setItem('tvAutoNextList', JSON.stringify(n.list)); } catch (e) {}
            location.href = to;
            return true;
          };

          function onEnded() {
            liveEnd();
            if (window.__tvAutoNextFired) return;
            window.__tvAutoNextFired = true;

            // The same order as the player's next button: StarScope's card for a 2026 video, else this page's carousel,
            // else the list remembered from the previous auto-advance (2.100.0: one place, neighbors()).
            var nb = neighbors(), list = nb.list, next = nb.next;
            if (next) {
              try { sessionStorage.setItem('tvAutoNextList', JSON.stringify(list)); } catch (e) {}
              location.href = next;
            } else {
              try { sessionStorage.removeItem('tvAutoNextList'); } catch (e) {}
              try { window.AndroidHost.exitFullScreen(); } catch (e) {}
            }
          }

          function hook() {
            // HTML5 video
            Array.from(document.querySelectorAll('video')).forEach(function(v) {
              if (!v.__tvEndedHooked) {
                v.__tvEndedHooked = true;
                v.addEventListener('ended', onEnded);
              }
            });

            // Vimeo iframe: official Player API when the page loaded it, otherwise raw postMessage
            Array.from(document.querySelectorAll('iframe[src*="vimeo.com"]')).forEach(function(iframe) {
              if (!iframe.__tvFinishHooked && typeof Vimeo !== 'undefined' && Vimeo.Player) {
                try {
                  var player = new Vimeo.Player(iframe);
                  player.on('ended', onEnded);
                  player.on('play', liveConfirm);
                  iframe.__tvFinishHooked = true;
                } catch (e) {}
              }
              try {
                iframe.contentWindow.postMessage('{"method":"addEventListener","value":"finish"}', '*');
                iframe.contentWindow.postMessage('{"method":"addEventListener","value":"play"}', '*');
                if (liveWatching()) {
                  iframe.contentWindow.postMessage('{"method":"addEventListener","value":"timeupdate"}', '*');
                  iframe.contentWindow.postMessage('{"method":"addEventListener","value":"pause"}', '*');
                }
              } catch (e) {}
            });
          }

          window.addEventListener('message', function(ev) {
            try {
              var data = typeof ev.data === 'string' ? JSON.parse(ev.data) : ev.data;
              if (data && (data.event === 'finish' || data.event === 'ended')) onEnded();
              if (data && (data.event === 'play' || data.event === 'playing')) { window.__tvPaused = false; liveConfirm(); }
              if (data && data.event === 'pause') window.__tvPaused = true;
              if (data && data.event === 'timeupdate') liveTimeSeen();
            } catch (e) {}
          });

          setInterval(hook, 1500);
          setInterval(liveStallCheck, 5000);
        })();
    """.trimIndent()

    // Puts the (cross-origin) video player's control overlay away: keyboard focus is moved from the
    // iframe to the box around it, which makes the player hide its controls. Pressing OK, Left or
    // Right on that box hands focus back to the player and the controls reappear. Moving the cursor
    // out of the player hides them straight away.
    private val playerControlsJs = """
        (function(){
          if (window.__tvPlayerCtlAttached) return;
          window.__tvPlayerCtlAttached = true;

          function playerFrame() {
            return document.querySelector('iframe[src*="vimeo.com"], iframe[src*="player"]');
          }

          window.__tvHidePlayerControls = function() {
            var f = playerFrame();
            if (!f || document.activeElement !== f) return false;
            var holder = f.parentElement;
            if (!holder) return false;
            if (!holder.hasAttribute('tabindex')) holder.setAttribute('tabindex', '-1');
            holder.__tvControlsHidden = true;
            try { holder.focus({ preventScroll: true }); } catch (e) { holder.focus(); }
            return true;
          };

          // ---- Commands from the app while the player is full screen (seek / play-pause) ----
          var tvTime = 0, tvPaused = false;
          window.addEventListener('message', function(ev) {
            try {
              var d = typeof ev.data === 'string' ? JSON.parse(ev.data) : ev.data;
              if (!d) return;
              if (d.event === 'timeupdate' && d.data) tvTime = d.data.seconds || 0;
              else if (d.event === 'play') tvPaused = false;
              else if (d.event === 'pause') tvPaused = true;
            } catch (err) {}
          });
          function post(f, obj) {
            try { f.contentWindow.postMessage(JSON.stringify(obj), '*'); } catch (err) {}
          }
          setInterval(function() {
            var f = playerFrame();
            if (!f) return;
            post(f, { method: 'addEventListener', value: 'timeupdate' });
            post(f, { method: 'addEventListener', value: 'pause' });
            post(f, { method: 'addEventListener', value: 'play' });
            post(f, { method: 'addEventListener', value: 'playing' });
            post(f, { method: 'addEventListener', value: 'bufferstart' });
            post(f, { method: 'addEventListener', value: 'bufferend' });
            post(f, { method: 'addEventListener', value: 'error' });
          }, 2000);

          // What the player last said, for the on-screen diagnostics and the stall check.
          var lastEv = '-', lastEvAt = Date.now();
          window.addEventListener('message', function(ev) {
            try {
              var d2 = typeof ev.data === 'string' ? JSON.parse(ev.data) : ev.data;
              if (d2 && d2.event && d2.event !== 'timeupdate') { lastEv = d2.event; lastEvAt = Date.now(); }
            } catch (err2) {}
          });
          window.__tvPlayState = function() { return tvTime.toFixed(1) + '|' + (tvPaused ? 1 : 0); };
          window.__tvDbg = function() {
            var ae = document.activeElement;
            var a = 'none';
            if (ae) {
              a = ae.tagName || '?';
              var cn = ae.className && ae.className.toString ? String(ae.className).split(' ')[0] : '';
              if (cn) a += '.' + cn;
            }
            return 't=' + tvTime.toFixed(1) + ' paused=' + (tvPaused ? 1 : 0) + ' ev=' + lastEv + '/' + Math.round((Date.now() - lastEvAt) / 1000) + 's ae=' + a + ' ' + location.pathname;
          };
          // A video that is stuck at the start: load the player again (at most twice per page), keeping the place
          // it was at, so a video that resumed where you left off does not start from 0:00.
          window.__tvReloadPlayer = function() {
            var f = playerFrame();
            if (!f || (window.__tvReloaded || 0) >= 2) return false;
            window.__tvReloaded = (window.__tvReloaded || 0) + 1;
            var done = false;
            function go(sec) {
              if (done) return;
              done = true;
              try {
                var base = f.src.split('#')[0];
                var keep = sec > 2 ? Math.floor(sec) : 0;
                f.src = 'about:blank';
                setTimeout(function() {
                  f.src = base + (keep ? '#t=' + keep + 's' : '');
                  f.__tvPlayer = null;
                  if (keep && typeof Vimeo !== 'undefined' && Vimeo.Player) {
                    setTimeout(function() {
                      try {
                        var np = f.__tvPlayer = new Vimeo.Player(f);
                        np.ready().then(function() {
                          return np.getCurrentTime().then(function(cur) {
                            if (cur < keep - 5) return np.setCurrentTime(keep);
                          });
                        }).then(function() { return np.play(); }).catch(function() {});
                      } catch (e5) {}
                    }, 1200);
                  }
                }, 300);
              } catch (err3) {}
              setTimeout(function() { if (window.__tvFocusBar) window.__tvFocusBar('play'); }, 1800);
            }
            try {
              var p0 = null;
              if (typeof Vimeo !== 'undefined' && Vimeo.Player) p0 = f.__tvPlayer || (f.__tvPlayer = new Vimeo.Player(f));
              if (p0) p0.getCurrentTime().then(go).catch(function() { go(0); });
              setTimeout(function() { go(tvTime); }, p0 ? 900 : 0);
            } catch (err4) { go(tvTime); }
            return true;
          };

          // Get the video going quickly. On the TV the first load often sits on the spinner and only a fresh load of the
          // player starts it, so: Play at 1.5 s, load the player again at 5 s if still at 0:00, Play at 9 s, load it again
          // at 16 s (at most twice per page), Play at 30 s. Once it has played, pausing and seeking are left alone.
          (function() {
            var born = Date.now(), step = 0;
            setInterval(function() {
              if (document.hidden || !playerFrame()) return;
              if (tvTime > 0.5) return;
              var t = (Date.now() - born) / 1000;
              if (t > 1.5 && step < 1) { step = 1; try { window.__tvPlayerCmd('play'); } catch (e1) {} }
              else if (t > 5 && step < 2) { step = 2; try { window.__tvReloadPlayer(); } catch (e2) {} }
              else if (t > 9 && step < 3) { step = 3; try { window.__tvPlayerCmd('play'); } catch (e3) {} }
              else if (t > 16 && step < 4) { step = 4; try { window.__tvReloadPlayer(); } catch (e4) {} }
              else if (t > 30 && step < 5) { step = 5; try { window.__tvPlayerCmd('play'); } catch (e5) {} }
            }, 500);
          })();

          // Quality list from the player: Auto first, then the resolutions from highest to lowest.
          window.__tvSortQualities = function(qs) {
            qs = (qs || []).slice();
            function num(q) { var n = parseInt(String(q.id), 10); return isNaN(n) ? 0 : n; }
            qs.sort(function(a, b) {
              if (a.id === 'auto') return -1;
              if (b.id === 'auto') return 1;
              return num(b) - num(a);
            });
            return qs;
          };

          window.__tvPlayerCmd = function(cmd, val) {
            var f = playerFrame();
            if (!f) return false;
            var p = null;
            if (typeof Vimeo !== 'undefined' && Vimeo.Player) {
              try { p = f.__tvPlayer || (f.__tvPlayer = new Vimeo.Player(f)); } catch (err) { p = null; }
            }
            if (cmd === 'seek') {
              if (p) {
                Promise.all([p.getCurrentTime(), p.getDuration()]).then(function(r) {
                  var t = Math.min(Math.max(0, r[0] + val), Math.max(0, r[1] - 1));
                  return p.setCurrentTime(t);
                }).catch(function() {});
              } else {
                post(f, { method: 'setCurrentTime', value: Math.max(0, tvTime + val) });
              }
            } else if (cmd === 'seekto') {
              // To a place in the video (the StarScope bell, 2.65.0).
              if (p) { p.setCurrentTime(Math.max(0, val)).catch(function() {}); } else { post(f, { method: 'setCurrentTime', value: Math.max(0, val) }); }
            } else if (cmd === 'play') {
              if (p) { p.play().catch(function() {}); } else { post(f, { method: 'play' }); }
            } else if (cmd === 'toggle') {
              if (p) {
                p.getPaused().then(function(paused) { return paused ? p.play() : p.pause(); }).catch(function() {});
              } else {
                post(f, { method: tvPaused ? 'play' : 'pause' });
              }
            }
            else if (cmd === 'mute' && p) {
              p.getVolume().then(function(v) { return p.setVolume(v > 0 ? 0 : 1); }).catch(function() {});
            } else if (cmd === 'speed' && p) {
              p.getPlaybackRate().then(function(r) {
                var rates = [0.75, 1, 1.25, 1.5, 2];
                var i = rates.indexOf(r);
                return p.setPlaybackRate(rates[(i + 1) % rates.length]);
              }).catch(function() {});
            } else if (cmd === 'quality' && p) {
              p.getQualities().then(function(qs) {
                qs = window.__tvSortQualities(qs);
                if (!qs.length) return;
                var cur = 0;
                for (var i = 0; i < qs.length; i++) { if (qs[i].active) cur = i; }
                return p.setQuality(qs[(cur + 1) % qs.length].id);
              }).catch(function() {});
            } else if (cmd === 'ccoff' && p) {
              p.disableTextTrack().catch(function() {});
            } else if (cmd === 'ccnative' && p) {
              p.getTextTracks().then(function(tr) {
                if (tr && tr.length) return p.enableTextTrack(tr[0].language, tr[0].kind);
              }).catch(function() {});
            } else if (cmd === 'captions' && p) {
              p.getTextTracks().then(function(tr) {
                if (!tr || !tr.length) return;
                var cur = -1;
                for (var i = 0; i < tr.length; i++) { if (tr[i].mode === 'showing') cur = i; }
                if (cur + 1 >= tr.length) return p.disableTextTrack();
                return p.enableTextTrack(tr[cur + 1].language, tr[cur + 1].kind);
              }).catch(function() {});
            }
            return true;
          };

          // Caption debugging: counts the caption lines the player reports while a track is showing.
          window.__tvCueCount = 0;
          window.__tvLastCue = '';
          function hookCues(f, p) {
            if (f.__tvCueHooked) return;
            f.__tvCueHooked = true;
            try {
              p.on('cuechange', function(e) {
                window.__tvCueCount++;
                try { window.__tvLastCue = (e && e.cues && e.cues.length) ? e.cues.map(function(c) { return c.text; }).join(' / ') : ''; } catch (x) {}
              });
            } catch (x) {}
          }

          // Fills window.__tvCcJson (asynchronously) with what the player says about its caption tracks.
          window.__tvCcRefresh = function() {
            var f = playerFrame();
            if (!f) { window.__tvCcJson = JSON.stringify({ err: 'no player frame' }); return; }
            if (typeof Vimeo === 'undefined' || !Vimeo.Player) { window.__tvCcJson = JSON.stringify({ src: f.src, err: 'player SDK not on page' }); return; }
            var p = null;
            try { p = f.__tvPlayer || (f.__tvPlayer = new Vimeo.Player(f)); } catch (err) { p = null; }
            if (!p) { window.__tvCcJson = JSON.stringify({ src: f.src, err: 'could not attach to player' }); return; }
            hookCues(f, p);
            try { p.getVideoId().then(function(v) { window.__tvVideoId = String(v); }).catch(function() {}); } catch (x) {}
            p.getTextTracks().then(function(tr) {
              window.__tvCcJson = JSON.stringify({
                src: f.src,
                tracks: (tr || []).map(function(t) { return { label: t.label, language: t.language, kind: t.kind, mode: t.mode }; }),
                cues: window.__tvCueCount,
                last: window.__tvLastCue
              });
            }).catch(function(e) { window.__tvCcJson = JSON.stringify({ src: f.src, err: String((e && e.message) || e) }); });
          };

          // Latest player state for the app's own full-screen button bar.
          window.__tvRefreshStatus = function() {
            var f = playerFrame();
            if (!f || typeof Vimeo === 'undefined' || !Vimeo.Player) return;
            var p = null;
            try { p = f.__tvPlayer || (f.__tvPlayer = new Vimeo.Player(f)); } catch (err) { p = null; }
            if (!p) return;
            hookCues(f, p);
            Promise.all([p.getPaused(), p.getCurrentTime(), p.getDuration(), p.getVolume(), p.getPlaybackRate(), p.getTextTracks(), p.getQualities().catch(function() { return []; })]).then(function(r) {
              var cc = 'Off';
              var tr = r[5] || [];
              for (var i = 0; i < tr.length; i++) { if (tr[i].mode === 'showing') cc = tr[i].label || tr[i].language; }
              var qs = r[6] || [], ql = '', qn = qs.length;
              for (var k = 0; k < qs.length; k++) { if (qs[k].active) ql = qs[k].label || qs[k].id; }
              var nb = {};
              try { nb = window.__tvNeighbors ? window.__tvNeighbors() : {}; } catch (e) {}
              var bl = false;
              try { bl = !!(window.__tvScopeHasBell && window.__tvScopeHasBell()); } catch (e) {}
              window.__tvStatusJson = JSON.stringify({ paused: r[0], t: r[1], d: r[2], vol: r[3], rate: r[4], cc: cc, ncc: tr.length, q: ql, nq: qn, pv: !!nb.prev, nx: !!nb.next, bl: bl });
            }).catch(function() {});
          };

          document.addEventListener('keydown', function(e) {
            var f = playerFrame();
            var ae = document.activeElement;
            if (!f || !ae || ae !== f.parentElement || !ae.__tvControlsHidden) return;
            var k = e.keyCode;
            if (k === 13 || k === 32 || k === 37 || k === 39 || k === 179) {
              e.preventDefault();
              e.stopPropagation();
              ae.__tvControlsHidden = false;
              f.focus();
            }
          }, true);

          document.addEventListener('mousemove', function(e) {
            var f = playerFrame();
            if (f && document.activeElement === f && e.target !== f) {
              window.__tvHidePlayerControls();
            }
          }, true);
        })();
    """.trimIndent()

    private val cardFavoriteToggleJs = """
        (function(){
          if (window.__tvCardFavoriteAttached) return;
          window.__tvCardFavoriteAttached = true;

          function host(msg) {
            if (window.AndroidHost && typeof window.AndroidHost.logDebug === 'function') window.AndroidHost.logDebug(msg);
          }

          function toggleCardFavorite(input) {
            var $ = window.jQuery || window.$;
            var targets = [];

            if (Array.isArray(input) || (input && typeof input.length === 'number' && !(input instanceof HTMLElement))) {
              for (var i = 0; i < input.length; i++) {
                if (input[i]) targets.push(input[i]);
              }
            } else if (input) {
              targets.push(input);
            }

            if (document.activeElement && targets.indexOf(document.activeElement) === -1) {
              targets.push(document.activeElement);
            }

            var targetContentId = null;
            var targetCard = null;

            for (var j = 0; j < targets.length; j++) {
              var el = targets[j];
              if (!el || typeof el.closest !== 'function') continue;
              if (el.closest('.slick-cloned')) continue;

              var cardContainer = el.closest('article, .content-list-item, .tile-inner, .slick-slide, .content-thumbnail-box, .content-thumbnail, .tv-card, .box-content') || el;
              var link = (cardContainer ? cardContainer.querySelector('a[href*="/contents/"], a[href*="/set/"]') : null) ||
                         el.closest('a[href*="/contents/"], a[href*="/set/"]') ||
                         el.querySelector('a[href*="/contents/"], a[href*="/set/"]');

              if (link) {
                var href = link.getAttribute('href') || link.href || '';
                // A video inside a set links as /set/<set>/contents/<video>: favourite the video, not the set.
                var match = href.match(/contents\/(\d+)/) || href.match(/set\/(\d+)/);
                if (match && match[1]) {
                  targetContentId = match[1];
                  targetCard = cardContainer;
                  break;
                }
              }
            }

            if (!targetContentId) return false;

            var isFavPage = window.location.pathname.indexOf('/favorites') !== -1 || window.location.pathname.indexOf('/favorite') !== -1;
            var isFavorited = isFavPage || (targetCard && (targetCard.classList.contains('is-favorite') || targetCard.dataset.tvFav === 'true'));
            var apiType = isFavorited ? 'DELETE' : 'POST';

            // Adding a video anywhere outside the Favorites page changes nothing on the card: the toast
            // is the only cue. On the Favorites page a removed video is dimmed, as well as the toast.
            function markRemoved() {
              if (!targetCard) return;
              targetCard.classList.remove('is-favorite');
              targetCard.dataset.tvFav = 'false';
              if (isFavPage) targetCard.style.setProperty('opacity', '0.3', 'important');
            }
            function markAdded() {
              if (targetCard) targetCard.dataset.tvFav = 'true';
            }

            function send() {
              $.apiCall({
                url: '/user_api/contents/' + targetContentId + '/favorites',
                type: apiType
              }).done(function(data) {
                if (apiType === 'DELETE') {
                  markRemoved();
                  host('Removed from Favorites');
                } else {
                  markAdded();
                  host('♥ Added to Favorites!');
                }
              }).fail(function(jqXHR) {
                if (jqXHR.status === 400) {
                  host('Please log in on Stardom World to sync favorites');
                } else if (jqXHR.status === 409 || (jqXHR.responseJSON && jqXHR.responseJSON.message === 'Already favorited')) {
                  $.apiCall({
                    url: '/user_api/contents/' + targetContentId + '/favorites',
                    type: 'DELETE'
                  }).done(function() {
                    markRemoved();
                    host('Removed from Favorites');
                  });
                } else {
                  var newFavState = !isFavorited;
                  if (newFavState) markAdded(); else markRemoved();
                  host(newFavState ? '♥ Added to Favorites!' : 'Removed from Favorites');
                }
              });
            }
            if ($ && $.apiCall) {
              send();
            } else if (window.__tvSiteApi) {
              // App page shell (2.71.0): the site's scripts aren't on this page; borrow the site's own call (sitegate.js).
              window.__tvSiteApi(function(q) { if (q) { $ = q; send(); } else host('Favorites API not available'); });
            } else {
              host('Favorites API not available');
            }
            return true;
          }

          window.__tvToggleCardFavorite = toggleCardFavorite;
        })();
    """.trimIndent()

    // Up/Down on the video listing pages (everything except the home page): one press moves to the
    // video directly above or below, scrolling it into view, instead of stepping through hidden stops.
    // The big "advanced search" block at the bottom of the video listing pages is not used on the TV and
    // flashed up while more videos loaded, so it is hidden. The header's own search box is left alone.
    private val hideBodySearchJs = """
        (function(){
          if (window.__tvHideBodySearch) return;
          window.__tvHideBodySearch = true;

          var css = document.createElement('style');
          css.id = 'tv-hide-body-search';
          css.textContent = '#search-section,[class*="search-detail"],[class*="detail-search"],[class*="advanced-search"],[class*="search-advanced"],[class*="search-modal"],[class*="search-form-area"]{display:none !important;}';
          (document.head || document.documentElement).appendChild(css);

          var HEADER = 'header, .box-header, #tv-header-flex-wrapper, .nav-inner, footer, #tv-sm';
          function sweep() {
            var fields = document.querySelectorAll('input[name^="q["], select[name^="q["], input[name="keyword"], form[action*="search"] input, form[action*="/contents"] input[type="text"]');
            fields.forEach(function(f) {
              if (f.closest(HEADER)) return;
              var node = f.closest('form') || f;
              for (var up = 0; up < 4; up++) {
                var par = node.parentElement;
                if (!par || par === document.body) break;
                // Climb to the module's own wrapper, never to something that also holds the videos.
                if (par.querySelector('.content-list, a.tv-thumbnail-link, .content-list-item, article, iframe') || par.closest(HEADER)) break;
                node = par;
              }
              if (node.querySelector('.content-list, a.tv-thumbnail-link, .content-list-item, article, iframe')) return;
              if (node.dataset.tvHidden !== '1') {
                node.dataset.tvHidden = '1';
                node.style.setProperty('display', 'none', 'important');
              }
            });
          }
          sweep();
          new MutationObserver(sweep).observe(document.documentElement, { childList: true, subtree: true });
          setInterval(function() { if (!(window.__tvRest && window.__tvRest())) sweep(); }, 1000);
        })();
    """.trimIndent()

    // Keeps the home page's banner and rows at one fixed distance from the top while the header settles.
    // The header is first drawn two rows tall, and the site sometimes lifts it out of the page flow a few
    // seconds later (e.g. coming back from another page): either one used to push the banner around.
    // Each frame, before it is painted, the grid's top margin is corrected, so it always appears in place.
    private val homeAnchorJs = """
        (function(){
          if (window.__tvHomeAnchor) return;
          var p = location.pathname;
          if (!(p === '/' || p === '/index.html' || p === '')) return;
          window.__tvHomeAnchor = true;

          var TARGET = 28;   // distance from the top of the page to the banner, in CSS pixels
          var started = performance.now();
          function step() {
            var grid = document.getElementById('tv-test-grid');
            if (grid) {
              var cur = grid.getBoundingClientRect().top + window.scrollY;
              var delta = TARGET - cur;
              if (Math.abs(delta) > 0.5) {
                var mt = parseFloat(grid.dataset.tvMt || '0') + delta;
                grid.dataset.tvMt = String(mt);
                grid.style.setProperty('margin-top', mt + 'px', 'important');
              }
            }
            if (performance.now() - started < 15000) requestAnimationFrame(step);
            else setTimeout(step, 400);
          }
          requestAnimationFrame(step);
        })();
    """.trimIndent()

    // The left slide-out menu: everything the site's top header used to hold (search, categories, favorites,
    // account, language) lives here instead. Left on the first card of any row or list opens it, Right closes it.
    private val sideMenuJs = """
        (function(){
          if (window.__tvSideMenu) return;
          var path0 = location.pathname;
          if (path0.indexOf('/login') === 0) return;
          window.__tvSideMenu = true;
          // 3.6.12: time marks for its start-up parts (page_ready menu_top), with usage numbers on
          if (window.__tvSub) window.__tvSubT = performance.now();

          var BASE = 'https://www.stardom-world.com';
          // Each entry: [English label, path, Japanese label]
          var SHOWS = [
            ['All Shows', '/contents/category/events', '大会アーカイブス（新着大会）'],
            ['LIVE & On-demand streaming', '/contents/category/live-archives', 'LIVE&見逃し配信'],
            ['Big Match', '/contents/category/bm2025', 'ビッグマッチ'],
            ['English Commentary', '/contents/category/english', 'English Commentary'],
            ['[Special Feature] 5\u2605STAR GP 2026', '/contents/category/fivestar2026', '【特集】5\u2605STAR GP 2026']
          ];
          var NEW_KEY = 'tvNewHrefV1';
          var HOME_ROWS_KEY = 'tvHomeRowsV1';
          // Under Home: the rows the home page itself shows (noted each time the home page loads, no extra request),
          // else the five known ones.
          function homeRows() {
            try {
              var saved = JSON.parse(lsGet(HOME_ROWS_KEY) || 'null');
              if (saved && saved.length) return saved.map(function(r) {
                var en = r[0], ja = r[2] || r[0];
                if (hasJa(en)) {
                  en = ja = r[0];
                  SHOWS.forEach(function(x) { if (hrefPath(r[1]) === x[1]) en = x[0]; });
                  if (en === '新着') en = 'New';
                  CHAMPS.forEach(function(x) { if (hrefPath(r[1]) === x[1]) en = x[0]; });
                  var dm = /^(\d{4})年代$/.exec(en);
                  if (dm) en = dm[1] + 's';
                  var ym = /^(\d{4})年$/.exec(en);
                  if (ym) en = ym[1];
                  // 2.131.0: the app's own word lists first (assets/shownames.js: show and match words), then the
                  // translator's answer; a title the translator never answered loses its Japanese rather than showing it.
                  if (hasJa(en) && window.__tvShowName) { var w1 = window.__tvShowName.match(en); if (w1 && !hasJa(w1)) en = w1; }
                  if (hasJa(en)) { var x1 = titleXl(en); if (x1 && !hasJa(x1)) en = x1; }
                  if (hasJa(en) && window.__tvShowName) { var w2 = window.__tvShowName.en(en, '', false); if (w2 && !hasJa(w2) && /[A-Za-z0-9]{2}/.test(w2)) en = w2; }
                }
                return [en, r[1], ja];
              });
            } catch (e) {}
            return staticHomeRows();
          }
          // What the Home drop-down / flyout lists: the main page itself, then the rows the main page shows.
          function homeList() { return [[T('Main page', 'メインページ'), '/', 'メインページ']].concat(homeRows()); }
          // English for a Japanese Home row title that none of the known lists cover: asked of the translator once, then kept.
          var TXL_KEY = 'tvTitleXlatV1', txlAsked = {};
          function titleXl(t) {
            var m = {};
            try { m = JSON.parse(lsGet(TXL_KEY) || '{}') || {}; } catch (e) {}
            if (m[t]) return m[t];
            if (!txlAsked[t] && window.AndroidHost && AndroidHost.translateTitle) {
              txlAsked[t] = 1;
              setTimeout(function() { try { AndroidHost.translateTitle(t); } catch (e) {} }, 1200 * Object.keys(txlAsked).length);
            }
            return t;
          }
          window.__tvTitleXlat = function(t, out) {
            var m = {};
            try { m = JSON.parse(lsGet(TXL_KEY) || '{}') || {}; } catch (e) {}
            m[t] = out;
            lsSet(TXL_KEY, JSON.stringify(m));
          };
          function hrefPath(h) { try { return new URL(h, location.href).pathname; } catch (e) { return String(h); } }
          function staticHomeRows() {
            return [['New', lsGet(NEW_KEY) || '/', '新着']].concat(SHOWS.slice(1));
          }
          // Shows: the big shows, the same list as the Show filter (assets/event_filters.json).
          // 2.129.0: your build's Shows menu opens the Shows page (StarScope show cards): All shows (the landing page),
          // then each brand; the shelf adds All shows by year.
          function showsScope() { try { return !!(AndroidHost.scopeOn && AndroidHost.scopeOn()); } catch (e) { return false; } }   // 2.132.0: wherever StarScope is on
          function showYears() {
            var out = [];
            for (var y = new Date().getFullYear(); y >= 2011; y--) out.push([String(y), '/mypage?tvscope=shows&sh=1&sy=' + y, String(y)]);
            return out;
          }
          function showsList() {
            if (showsScope()) {
              var so = [['All Shows', '/mypage?tvscope=shows&sh=1', 'すべての大会']];
              try { (JSON.parse(AndroidHost.eventFiltersJson()).shows || []).forEach(function(x) { so.push([x.name, '/mypage?tvscope=shows&sh=1&sb=' + encodeURIComponent(x.name), x.name]); }); } catch (e) {}
              return [so[0]].concat(so.slice(1).sort(function(a, b) { return String(a[0]).localeCompare(String(b[0]), 'en', { sensitivity: 'base' }); }));
            }
            var out = [[SHOWS[0][0], SHOWS[0][1], SHOWS[0][2]]];
            try {
              var d = JSON.parse(AndroidHost.eventFiltersJson());
              (d.shows || []).forEach(function(x) {
                out.push([x.name, '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(x.search) + '&activetab=contents&page=1&tvev=1&tvsh=' + encodeURIComponent(x.name), x.name]);
              });
            } catch (e) {}
            // Same order as the Show filter's drop-down: A to Z (the first entry stays on top).
            var rest = out.slice(1).sort(function(a, b) { return String(a[0]).localeCompare(String(b[0]), 'en', { sensitivity: 'base' }); });
            out = [out[0]].concat(rest);
            return out;
          }
          // ---- schedule: assets/schedule.json (or the copy the app downloaded), all times kept as moments in time
          var SCHED_REM_KEY = 'tvSchedRemV1', SCHED_FIRED_KEY = 'tvSchedFiredV1';
          var schedCache = null, posterCache = {};
          function schedEvents() {
            if (schedCache) return schedCache;
            var out = [];
            try {
              var d = JSON.parse(AndroidHost.scheduleJson());
              (d.events || []).forEach(function(e) {
                var t = Date.parse(e.start);
                if (isNaN(t) || e.own === false) return;
                e._t = t;
                e._doors = Date.parse(e.doors || '') || 0;
                e._fc = Date.parse(e.fc || '') || 0;
                out.push(e);
              });
              out.sort(function(a, b) { return a._t - b._t; });
            } catch (err) {}
            schedCache = out;
            return out;
          }
          // The show is over when the player reported finish after it started (see liveEnd on the video page).
          function schedEnded(e) {
            try {
              var c = JSON.parse(lsGet('tvLiveEndV1') || 'null');
              return !!(c && c.t >= e._t && c.id === lsGet('tvLiveCardV1'));
            } catch (x) { return false; }
          }
          // Live from the listed start (or when the player has been seen playing a little earlier).
          function schedIsLive(e) {
            if (e._t <= Date.now()) return true;
            try { var c = JSON.parse(lsGet('tvLiveConfirmV1') || 'null'); return !!(c && c.id === lsGet('tvLiveCardV1') && c.t >= e._t - 5 * 60000); } catch (x) { return false; }
          }
          function schedUpcoming() { var n = Date.now(); return schedEvents().filter(function(e) { return e._t + 3 * 3600000 > n && !(e._t <= n && schedEnded(e)); }); }
          function schedById(id) { var l = schedEvents(); for (var i = 0; i < l.length; i++) if (l[i].id === id) return l[i]; return null; }
          function schedLeft(e) {
            var ms = e._t - Date.now();
            if (ms <= 0) return T('LIVE NOW', '開催中');
            var m = Math.floor(ms / 60000), d = Math.floor(m / 1440), h = Math.floor((m % 1440) / 60);
            if (d > 0) return d + 'D ' + h + 'H';
            if (h > 0) return h + 'H ' + (m % 60) + 'M';
            return m + 'M';
          }
          function schedLoc() { return isJa() ? 'ja-JP' : undefined; }
          function fmtDay(ms) { try { return new Date(ms).toLocaleDateString(schedLoc(), { weekday: 'short', month: 'short', day: 'numeric' }); } catch (x) { return ''; } }
          function fmtTime(ms) { try { return new Date(ms).toLocaleTimeString(schedLoc(), { hour: 'numeric', minute: '2-digit' }); } catch (x) { return ''; } }
          function fmtTimeZ(ms) {
            var t = fmtTime(ms), z = '';
            try {
              new Intl.DateTimeFormat(schedLoc(), { hour: 'numeric', timeZoneName: 'short' }).formatToParts(new Date(ms)).forEach(function(p) { if (p.type === 'timeZoneName') z = p.value; });
            } catch (x) {}
            return z ? t + ' ' + z : t;
          }
          function fmtJst(ms, withDate) {
            try {
              var o = { timeZone: 'Asia/Tokyo', hour: '2-digit', minute: '2-digit', hour12: false };
              if (withDate) { o.month = 'short'; o.day = 'numeric'; }
              return new Date(ms).toLocaleString('en-US', o).replace(',', '') + ' JST';
            } catch (x) { return ''; }
          }
          function remGet() { try { return JSON.parse(lsGet(SCHED_REM_KEY) || '{}') || {}; } catch (x) { return {}; } }
          function remSet(id, off) {
            var r = remGet();
            if (off === null || off === undefined) delete r[id]; else r[id] = off;
            lsSet(SCHED_REM_KEY, JSON.stringify(r));
          }
          // Poster art: only private builds have it; public builds return an empty address and show no artwork.
          function posterFor(e) {
            var m = e.poster || '';
            if (posterCache[m]) return posterCache[m];
            var u = '';
            try {
              if (AndroidHost.showPosters && AndroidHost.showPosters()) {
                u = AndroidHost.posterDataUrl(m) || '';
                if (!u && m.length > 6) u = AndroidHost.posterDataUrl(m.slice(0, 6)) || '';   // the month's poster, until this show's own has downloaded
              }
            } catch (x) {}
            if (u) posterCache[m] = u;
            return u;
          }
          function bellSvg(on, size) {
            return '<svg width="' + size + '" height="' + size + '" viewBox="0 0 24 24" fill="' + (on ? '#F4C242' : 'none') + '" stroke="' + (on ? '#F4C242' : 'currentColor') + '" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 8a6 6 0 0 1 12 0c0 7 3 8 3 8H3s3-1 3-8"/><path d="M10 21a2 2 0 0 0 4 0"/></svg>';
          }
          function schedPillHtml() {
            var up = schedUpcoming()[0];
            if (!up) return '';
            var l = schedLeft(up);
            if (schedIsLive(up)) return '<em class="tv-sch-pill" style="background:#D62839;color:#fff;">' + esc(T('LIVE NOW', '開催中')) + '</em>';
            return '<em class="tv-sch-pill">' + esc(T('NEXT ', 'あと') + l) + '</em>';
          }
          // Where "Watch live" goes: the show's own video page once the home card has been seen, else the LIVE list.
          function schedWatchPath(e) {
            try {
              var c = JSON.parse(lsGet('tvLiveCardEvV1') || 'null');
              if (c && c.ev === e.id && c.id) return '/contents/' + c.id;
            } catch (x) {}
            return '/contents/category/live-archives';
          }
          // ---- PPV shows (sold and streamed by Stagecrowd, not on Stardom World). Their state comes only from the dates
          // in the schedule file: sale start, show start, replay end. Whether you bought is a switch you set yourself.
          var PPV_TEST_URL = 'https://intl.stagecrowd.live/s/scint/page/live_player_test';
          var PPV_SIGNUP_URL = 'https://intl.stagecrowd.live/s/scint/member/add';
          var PPV_LOGIN_URL = 'https://intl.stagecrowd.live/s/scint/login';
          function ppvMs(s) { var t = Date.parse(s || ''); return isNaN(t) ? 0 : t; }
          function fmtMD(ms) { try { return new Date(ms).toLocaleDateString(schedLoc(), { month: 'short', day: 'numeric' }); } catch (x) { return ''; } }
          // A PPV show is "listed" once its Stagecrowd page is known. Until then (a show flagged as PPV by the daily file or
          // the roster file before Stagecrowd has it) it is "not on sale yet": no Buy or Watch, reminders still work.
          function ppvListed(e) { return !!(e && e.ppv && (e.ppv.page || e.ppv.url)); }
          function ppvReplayEnd(e) { return ppvMs(e.ppv && e.ppv.replay_end) || (e._t + 14 * 86400000); }
          function ppvState(e) {
            if (!e || !e.ppv) return '';
            var n = Date.now(), ss = ppvMs(e.ppv.sale_start);
            if (e._t > n) return (!ppvListed(e) || (ss && n < ss)) ? 'soon' : 'sale';
            if (n < e._t + 3 * 3600000) return 'live';
            return n < ppvReplayEnd(e) ? 'replay' : 'ended';
          }
          function ppvBoughtMap() { try { return JSON.parse(lsGet('tvPpvBoughtV1') || '{}') || {}; } catch (x) { return {}; } }
          function ppvBought(id) { return !!ppvBoughtMap()[id]; }
          function ppvSetBought(id, on) { var m = ppvBoughtMap(); if (on) m[id] = 1; else delete m[id]; lsSet('tvPpvBoughtV1', JSON.stringify(m)); }
          function ppvYen(n) { return '\u00a5' + String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ','); }
          function ppvPrice(p) {
            if (p.total) return ppvYen(p.total);
            if (p.price) return ppvYen(p.price) + T(' + fee', ' + 手数料');
            return '';
          }
          function ppvChips(e) {
            var st = ppvState(e), style = '', lbl = '';
            if (st === 'soon') lbl = T('NOT ON SALE YET', '発売前');
            else if (st === 'sale') lbl = T('ON SALE', '発売中') + (ppvMs(e.ppv.sale_end) ? ' \u00b7 ' + T('UNTIL ', '') + fmtMD(ppvMs(e.ppv.sale_end)) + T('', 'まで') : '');
            else if (st === 'live') { lbl = T('LIVE NOW', '開催中'); style = 'background:#D62839;color:#fff;'; }
            else if (st === 'replay') lbl = T('REPLAY \u00b7 UNTIL ', '見逃し配信 ') + fmtMD(ppvReplayEnd(e)) + T('', 'まで');
            else lbl = T('REPLAY ENDED', '見逃し配信終了');
            return '<span class="tv-sch-tg" style="background:#7B5CFF;color:#fff;">PPV</span><span class="tv-sch-tg" style="' + style + '">' + esc(lbl) + '</span>';
          }
          function ppvMainBtn(e) {
            var st = ppvState(e), id = esc(e.id);
            if (st === 'live') return '<a class="tv-sm-fi tv-sch-btn tv-sch-watch" tabindex="0" data-ppv="watch" data-id="' + id + '"><span>&#9654;</span><span>' + esc(T('Watch live', 'ライブを見る')) + '</span></a>';
            if (st === 'replay') return '<a class="tv-sm-fi tv-sch-btn" tabindex="0" data-ppv="watch" data-id="' + id + '"><span>&#9654;</span><span>' + esc(T('Watch replay', '見逃し配信を見る')) + '</span></a>';
            if (st === 'sale') return '<a class="tv-sm-fi tv-sch-btn" tabindex="0" data-ev="' + id + '"><span>' + esc(T('Get the PPV', 'PPVを購入')) + '</span></a>';
            return '';
          }
          // The newest PPV show whose replay is still on: shown as the first box of Past shows.
          function ppvReplayBox() {
            var l = schedEvents().filter(function(e) { return ppvState(e) === 'replay'; });
            l.sort(function(a, b) { return b._t - a._t; });
            return l.length ? schedTileHtml(l[0]) : '';
          }
          // Leaving for Stagecrowd from the details page: remember which show, so Back (which reloads this page)
          // reopens its details page instead of landing on whatever page was underneath.
          function ppvGo(url) {
            try { if (evEl && evId) lsSet('tvPpvReturnV1', JSON.stringify({ id: evId, t: Date.now() })); } catch (x) {}
            go(url);
          }
          function ppvReturn() {
            try {
              var r = JSON.parse(lsGet('tvPpvReturnV1') || 'null');
              if (!r) return;
              lsSet('tvPpvReturnV1', '');
              if (Date.now() - r.t > 30 * 60000 || !schedById(r.id) || evEl) return;
              evOpen(r.id);
            } catch (x) {}
          }
          setTimeout(ppvReturn, 1200);
          function ppvAct(id, act) {
            var e = schedById(id), p = e && e.ppv;
            if (!p) return;
            var url = p.page || p.url || '';
            if (act === 'test') { ppvGo(PPV_TEST_URL); return; }
            if (act === 'signup') { ppvGo(PPV_SIGNUP_URL); return; }
            if (act === 'bought') { ppvSetBought(id, !ppvBought(id)); evOpen(id); return; }
            if (act === 'phone') { if (url) ppvQrOpen(e); return; }
            if (act === 'qrclose') { ppvQrClose(); return; }
            if (act === 'signin') { ppvGo(PPV_LOGIN_URL); return; }   // their login page (it links to registration too); it returns to the show page
            if (!url) return;
            if (act === 'buy') url += '#tv=buy';       // their page opens on the "Purchase tickets" tab
            else if (act === 'watch') url = (ppvState(e) === 'replay' && p.watch_url) ? p.watch_url : url + '#tv=watch';   // the replay's own address, else their "Viewing page" tab
                        ppvGo(url);
          }
          // "Buy on your phone": a QR code of their show page, big and white so a phone camera reads it from the couch.
          function ppvQrOpen(e) {
            if (!evEl || !e.ppv) return;
            var url = e.ppv.page || e.ppv.url || '', svg = '';
            try {
              var lib = (new Function(AndroidHost.assetJs('qrcode.js') + ';return qrcode;'))();
              var qr = lib(0, 'M'); qr.addData(url); qr.make();
              svg = qr.createSvgTag({ cellSize: 6, margin: 2, scalable: true });
            } catch (x) {}
            ppvQrClose();
            var inn = evEl.querySelector('.tv-ev-in'); if (inn) inn.style.display = 'none';
            var m = document.createElement('div');
            m.className = 'tv-ppv-qr';
            m.innerHTML = '<div class="tv-ppv-qrbox">' + (svg || '<div style="color:#111;padding:20px;">QR unavailable</div>') + '</div>' +
              '<div class="tv-ppv-qrtx"><div class="tv-ev-h">' + esc(T('Buy on your phone', 'スマホで購入')) + '</div>' +
              '<div class="tv-ppv-qrs">' + esc(T('1. Point your phone camera at the code.', '1. スマホのカメラでコードを読み取ります。')) + '</div>' +
              '<div class="tv-ppv-qrs">' + esc(T('2. Sign in with the same Stagecrowd account, then buy on the Purchase tab.', '2. 同じStagecrowdアカウントでログインし、購入タブから購入します。')) + '</div>' +
              '<div class="tv-ppv-qrs">' + esc(T('3. Come back here and press Watch.', '3. ここに戻って「視聴」を押します。')) + '</div>' +
              '<div class="tv-ppv-qru">' + esc(url.replace(/^https?:\/\//, '')) + '</div>' +
              '<a class="tv-ev-b tv-ppv-b" tabindex="0" data-ppv="qrclose" data-id="' + esc(e.id) + '" style="align-self:flex-start;">' + esc(T('Close', '閉じる')) + '</a></div>';
            evEl.appendChild(m);
            var c = m.querySelector('.tv-ev-b'); if (c) { try { c.focus({ preventScroll: true }); } catch (x) { c.focus(); } }
          }
          function ppvQrClose() {
            if (!evEl) return false;
            var m = evEl.querySelector('.tv-ppv-qr');
            if (!m) return false;
            m.parentNode.removeChild(m);
            var inn = evEl.querySelector('.tv-ev-in'); if (inn) inn.style.display = '';
            var b = evEl.querySelector('.tv-ppv-b[data-ppv="phone"]'); if (b) { try { b.focus({ preventScroll: true }); } catch (x) { b.focus(); } }
            return true;
          }
          function ppvStepsHtml(e) {
            var st = ppvState(e), id = esc(e.id), p = e.ppv, bought = ppvBought(e.id), price = ppvPrice(p);
            function b(act, label, extra) { return '<a class="tv-ev-b tv-ppv-b' + (extra || '') + '" tabindex="0" data-ppv="' + act + '" data-id="' + id + '">' + esc(label) + '</a>'; }
            function box(n, ttl, sub, btns, done) { return '<div class="tv-ppv-step"><div class="tv-ppv-h"><div class="tv-ppv-n' + (done ? ' tv-ppv-done' : '') + '">' + (done ? '\u2713' : n) + '</div><div class="tv-ppv-t">' + esc(ttl) + '</div></div><div class="tv-ppv-s">' + esc(sub) + '</div><div class="tv-ppv-bt">' + btns + '</div></div>'; }
            var watchLbl = st === 'live' ? T('Watch live', 'ライブを見る') : st === 'replay' ? T('Watch replay', '見逃し配信を見る') : T('Open their page', '配信ページを開く');
            var buyOk = st !== 'ended' && ppvListed(e), listed = ppvListed(e);
            return '<div class="tv-ev-k" style="margin-top:14px;">' + esc(T('FOUR STEPS \u00b7 EACH OPENS STAGECROWD INSIDE THE APP, BACK RETURNS HERE', '4つのステップ \u00b7 Stagecrowdがアプリ内で開きます。戻るでここに戻ります')) + '</div>' +
              '<div class="tv-ppv-steps">' +
              box(1, T('Test playback', '再生テスト'), T('Free check that it plays on this TV.', 'このテレビで再生できるか無料で確認します。'), b('test', T('Run the test', 'テストする'))) +
              box(2, T('Sign up or sign in', '登録・ログイン'), T('New here? Their sign-in page has Register.', '初めての方は、ログイン画面から新規登録できます。'), b('signin', T('Sign in', 'ログイン'))) +
              box(3, T('Buy', '購入'), (price ? price + ' \u00b7 ' : '') + T('Scan a code and pay on your phone.', 'コードを読み取り、スマホで購入します。'), buyOk ? b('phone', T('Buy', '購入')) : '') +
              box(4, T('Watch', '視聴'), listed ? T('Unlocks at showtime, or when the replay is up.', '開演時、または見逃し配信の公開後に見られます。') : T('Buy and Watch open once the show is on Stagecrowd.', 'Stagecrowdに掲載されると購入・視聴できます。'), listed ? b('watch', watchLbl) : '', false) +
              '</div>';
          }
          function schedTileHtml(e) {
            var p = posterFor(e), on = remGet()[e.id] !== undefined, ppv = !!e.ppv, pst = ppvState(e), live = ppv ? pst === 'live' : schedIsLive(e), wp = schedWatchPath(e);
            return '<div class="tv-sch-tile">' +
              (p ? '<img class="tv-sch-poster" src="' + p + '" alt="">' : '') +
              '<div class="tv-sch-info">' +
              (ppv ? '<div class="tv-sch-lbl">' + ppvChips(e) + '</div>' : live
                ? '<div class="tv-sch-lbl"><span style="display:inline-flex;align-items:center;gap:7px;background:#D62839;color:#fff;font-weight:900;font-size:13px;letter-spacing:1px;padding:4px 10px;border-radius:5px;"><span style="width:8px;height:8px;border-radius:4px;background:#fff;animation:tvLivePulse 1.4s infinite;"></span>' + esc(T('LIVE NOW', '開催中')) + '</span><span>' + esc(T('Streaming now', '配信中')) + '</span></div>'
                : '<div class="tv-sch-lbl"><span class="tv-sch-tg">' + esc(T('NEXT LIVE', '次の大会')) + '</span><span>' + esc(T('in ', 'あと') + schedLeft(e).toLowerCase()) + '</span></div>') +
              '<div class="tv-sch-ttl">' + esc(e.title) + '</div>' +
              '<div class="tv-sch-v">' + esc(e.venue || '') + '</div>' +
              '<div class="tv-sch-when">' + esc(fmtDay(e._t) + ' · ' + fmtTimeZ(e._t)) + '</div>' +
              '<div class="tv-sch-jst">' + esc(T('Your time', 'お使いの時刻') + ' · ' + fmtJst(e._t, true)) + (ppv && ppvPrice(e.ppv) ? ' \u00b7 ' + ppvPrice(e.ppv) : '') + '</div>' +
              '<div class="tv-sch-btns">' +
              (ppv ? ppvMainBtn(e) : '') +
              (live && !ppv ? '<a class="tv-sm-fi tv-sch-btn tv-sch-watch" tabindex="0" data-go="' + esc(wp) + '" href="' + esc(absUrl(wp)) + '"><span>&#9654;</span><span>' + esc(T('Watch live', 'ライブを見る')) + '</span></a>' : '') +
              (ppv && pst !== 'soon' && pst !== 'sale' ? '' : '<a class="tv-sm-fi tv-sch-btn" tabindex="0" data-rem="' + esc(e.id) + '">' + bellSvg(on, 18) + '<span>' + esc(on ? T('Reminder set', '通知オン') : T('Remind me', '通知する')) + '</span></a>') +
              '<a class="tv-sm-fi tv-sch-btn" tabindex="0" data-ev="' + esc(e.id) + '">' + esc(T('Details', '詳細')) + '</a>' +
              '</div></div></div>';
          }
          function schedRowHtml(e) {
            var on = remGet()[e.id] !== undefined;
            return '<div class="tv-sch-row">' +
              '<a class="tv-sm-fi tv-sch-main" tabindex="0" data-ev="' + esc(e.id) + '">' +
              '<span class="tv-sch-d">' + esc(fmtDay(e._t) + ' · ' + fmtTimeZ(e._t)) + '</span>' +
              '<span class="tv-sch-t">' + esc(e.short || e.title) + '</span>' +
              '<span class="tv-sch-s">' + esc((e.venue || '') + ' · ' + fmtJst(e._t, true)) + '</span></a>' +
              '<a class="tv-sm-fi tv-sch-bellb" tabindex="0" data-rem="' + esc(e.id) + '" aria-label="Reminder">' + bellSvg(on, 20) + '</a></div>';
          }
          // Reminder buttons: one press sets a 15 minute reminder, or clears the one that is set.
          function schedToggleRem(id) {
            var on = remGet()[id] !== undefined;
            remSet(id, on ? null : 15);
            if (shelfEl) { var up = shelfEl.querySelectorAll('[data-rem="' + id + '"]'); Array.prototype.forEach.call(up, function(a) {
              var big = a.classList.contains('tv-sch-btn');
              a.innerHTML = bellSvg(!on, big ? 18 : 20) + (big ? '<span>' + esc(!on ? T('Reminder set', '通知オン') : T('Remind me', '通知する')) + '</span>' : '');
            }); }
          }
          // The event page: poster (private builds), your time, the venue's time and when to be reminded.
          var evEl = null, evId = null;
          function evClose() { if (evEl && evEl.parentNode) evEl.parentNode.removeChild(evEl); evEl = null; evId = null; setNativeFlag(false); try { document.documentElement.classList.remove('tv-ev-open'); } catch (x) {} }
          function evStatus() {
            if (!evEl) return;
            var e = schedById(evId), off = remGet()[evId], st = evEl.querySelector('.tv-ev-st');
            if (!e || !st) return;
            st.textContent = off === undefined ? T('No reminder set', '通知は設定されていません') : T('Reminder: ', '通知: ') + fmtDay(e._t - off * 60000) + ' ' + fmtTime(e._t - off * 60000);
            Array.prototype.forEach.call(evEl.querySelectorAll('.tv-ev-b'), function(b) {
              b.classList.toggle('tv-ev-on', off !== undefined && parseInt(b.getAttribute('data-off'), 10) === off);
            });
          }
          function matchCardHtml(e) {
            var ms = e.matches;
            if (!ms || !ms.length) return e._t + 3 * 3600000 > Date.now() ? '<div class="tv-ev-mc-none" style="margin-top:18px;color:#9aa6b4;font-size:15px;">' + esc(T('Match card not announced yet', '対戦カードは未発表です')) + '</div>' : '';
            var priv = false;
            try { priv = !!(AndroidHost.showPosters && AndroidHost.showPosters()); } catch (x) {}
            return '<div class="tv-ev-mc">' +
              ms.map(function(m) {
                var ja = isJa() && m.sides_ja && m.sides_ja.length === (m.sides || []).length;
                var list = ja ? m.sides_ja : (m.sides || []);
                var sep = ' <span class="tv-ev-vs">vs</span> ';
                // Private build: one line break per match, after the first vs (Name vs / Name vs Name).
                if (!list.length) return '<div class="tv-ev-m"><div class="tv-ev-mt">' + esc(isJa() && m.type_ja ? m.type_ja : (m.type || '')) + '</div></div>';
                var sides = list.map(function(x) { return esc(x); }).map(function(x, i, a) { return i === 0 ? x : (i === 1 && priv ? ' <span class="tv-ev-vs">vs</span><br>' : sep) + x; }).join('');
                return '<div class="tv-ev-m"><div class="tv-ev-mt">' + esc(isJa() && m.type_ja ? m.type_ja : (m.type || '')) + '</div><div class="tv-ev-ms">' + sides + '</div></div>';
              }).join('') + '</div>';
          }
          function evOpen(id) {
            var e = schedById(id);
            if (!e) return;
            try { closeMenu(); } catch (x) {}
            evClose();
            evId = id;
            var p = posterFor(e);
            var offs = [[15, T('15 min before', '15分前')], [0, T('At start', '開始時')], [60, T('1 hour before', '1時間前')], [1440, T('Day before', '前日')]];
            var btns = offs.map(function(o) { return '<a class="tv-ev-b" tabindex="0" data-off="' + o[0] + '">' + esc(o[1]) + '</a>'; }).join('');
            var times = '';
            if (e._doors) times += esc(T('Doors ', '開場 ') + fmtTime(e._doors));
            if (e._fc) times += esc((times ? ' · ' : '') + T('FC priority entry ', 'FC先行 ') + fmtTime(e._fc));
            var first = schedUpcoming()[0];
            evEl = document.createElement('div');
            evEl.id = 'tv-ev';
            evEl.className = 'notranslate';
            evEl.setAttribute('translate', 'no');
            evEl.innerHTML = '<div class="tv-ev-in">' +
              (p ? '<div class="tv-ev-pc"><img src="' + p + '" alt=""></div>' : '') +
              '<div class="tv-ev-tx">' +
              (e.ppv ? '<div class="tv-ev-lbl">' + ppvChips(e) + '</div>' : '<div class="tv-ev-top">' + esc(e._t + 3 * 3600000 > Date.now() ? T('UPCOMING SHOW', '今後の大会') : T('SHOW', '大会')) + '</div>') +
              ((e.ppv && ppvState(e) !== 'soon' && ppvState(e) !== 'sale') ? '' : '<div class="tv-ev-lbl">' + (first && first.id === e.id ? (schedIsLive(e) && first.id === e.id ? '<span class="tv-sch-tg" style="background:#D62839;color:#fff;">' + esc(T('LIVE NOW', '開催中')) + '</span>' : '<span class="tv-sch-tg">' + esc(T('NEXT LIVE', '次の大会')) + '</span>') : '') + '<span>' + esc(schedIsLive(e) && first && first.id === e.id ? T('Streaming now', '配信中') : e._t > Date.now() ? T('in ', 'あと') + schedLeft(e).toLowerCase() : T('Show over', '終了')) + '</span></div>') +
              '<div class="tv-ev-h">' + esc(e.title) + '</div>' +
              '<div class="tv-ev-cols">' + (e._t + 3 * 3600000 < Date.now() ? '' : '<div><div class="tv-ev-k">' + esc(T('YOUR TIME', 'お使いの時刻')) + '</div><div class="tv-ev-big">' + esc(fmtDay(e._t) + ', ' + fmtTimeZ(e._t)) + '</div><div class="tv-ev-s">' + times + '</div></div>') +
              '<div><div class="tv-ev-k">' + esc(T('AT THE VENUE (JST)', '現地時間 (JST)')) + '</div><div class="tv-ev-mid">' + esc(fmtJst(e._t, true)) + '</div><div class="tv-ev-s">' + esc(e.venue || '') + '</div></div></div>' +
              (e.ppv ? ppvStepsHtml(e) : '') +
              (!e.ppv || ppvState(e) === 'soon' || ppvState(e) === 'sale' ? '<div class="tv-ev-k" style="margin-top:18px;">' + esc(T('REMIND ME', '通知')) + '</div>' +
              '<div class="tv-ev-bs">' + btns + '</div><div class="tv-ev-st"></div>' : '') + matchCardHtml(e) +
              '<div class="tv-ev-hint">' + esc(T('Left for the menu \u00b7 OK on a time again clears it \u00b7 Back closes this page', '左でメニュー \u00b7 同じ時間をもう一度押すと解除 \u00b7 戻るで閉じる')) + '</div>' +
              '</div></div>';
            document.body.appendChild(evEl);
            try { document.documentElement.classList.add('tv-ev-open'); } catch (x) {}
            setNativeFlag(true);   // Back now comes to this page first, not to the app
            evStatus();
            var cur = remGet()[id], fb = null;
            Array.prototype.forEach.call(evEl.querySelectorAll('.tv-ev-b'), function(b) { if (cur !== undefined && parseInt(b.getAttribute('data-off'), 10) === cur) fb = b; });
            if (!fb && e.ppv) fb = evEl.querySelector('.tv-ppv-b[data-ppv="watch"]') || evEl.querySelector('.tv-ppv-b[data-ppv="buy"]');
            if (!fb) fb = evEl.querySelector('.tv-ev-b');
            if (fb) { try { fb.focus({ preventScroll: true }); } catch (x) { fb.focus(); } }
          }
          function evPick(b) {
            if (b.getAttribute('data-ppv')) { ppvAct(b.getAttribute('data-id'), b.getAttribute('data-ppv')); return; }
            var off = parseInt(b.getAttribute('data-off'), 10), cur = remGet()[evId];
            remSet(evId, cur === off ? null : off);
            var f = {}; try { f = JSON.parse(lsGet(SCHED_FIRED_KEY) || '{}') || {}; } catch (x) {}
            Object.keys(f).forEach(function(k) { if (k.indexOf(evId + ':') === 0) delete f[k]; });
            lsSet(SCHED_FIRED_KEY, JSON.stringify(f));
            evStatus();
          }
          function evHalt(e) { e.preventDefault(); e.stopPropagation(); if (e.stopImmediatePropagation) e.stopImmediatePropagation(); }
          if (window.__tvSub) window.__tvSub('mSetup');
          window.addEventListener('keydown', function(e) {
            if (!evEl || isOpen) return;   // while the menu is open on top, the menu handles the keys
            var k = e.keyCode, bs = Array.prototype.slice.call(evEl.querySelectorAll('.tv-ev-b')).filter(function(b) { return b.offsetParent !== null; }), cur = document.activeElement, i = bs.indexOf(cur);
            evHalt(e);
            if (k === 27 || k === 4 || k === 8) { if (!ppvQrClose()) evClose(); return; }
            if (k === 37 && i <= 0) { openMenu(); return; }   // the menu opens over this page, which stays underneath
            if (k === 37 || k === 38) { if (bs.length) { var a = bs[Math.max(0, i - 1)]; a.focus(); } return; }
            if (k === 39 || k === 40) { if (bs.length) { var b2 = bs[Math.min(bs.length - 1, i + 1)]; b2.focus(); } return; }
            if ((k === 13 || k === 23 || k === 32) && i >= 0) evPick(cur);
          }, true);
          document.addEventListener('click', function(e) {
            var t = e.target && e.target.closest ? e.target.closest('[data-ev],[data-rem],[data-ppv],.tv-ev-b,#tv-rem-toast') : null;
            if (!t) return;
            if (t.id === 'tv-rem-toast') { evHalt(e); var tid = t.getAttribute('data-id'); toastHide(); evOpen(tid); return; }
            if (t.getAttribute('data-ppv')) { evHalt(e); ppvAct(t.getAttribute('data-id'), t.getAttribute('data-ppv')); return; }
            if (t.classList.contains('tv-ev-b')) { evHalt(e); evPick(t); return; }
            if (t.getAttribute('data-ev')) { evHalt(e); evOpen(t.getAttribute('data-ev')); return; }
            if (t.getAttribute('data-rem')) { evHalt(e); schedToggleRem(t.getAttribute('data-rem')); }
          }, true);
          // Reminder toast (while the app is open): top right, leaves by itself.
          var toastTimer = null;
          function toastHide() { var t = document.getElementById('tv-rem-toast'); if (t && t.parentNode) t.parentNode.removeChild(t); if (toastTimer) { clearTimeout(toastTimer); toastTimer = null; } }
          function toastShow(e) {
            toastHide();
            var ms = e._t - Date.now(), mins = Math.max(0, Math.ceil(ms / 60000));
            var head = ms <= 0 ? T('STARTING NOW', 'まもなく開始') : mins >= 120 ? T('STARTS IN ', 'あと') + Math.floor(mins / 60) + T(' H', '時間') : T('STARTS IN ', 'あと') + mins + T(' MIN', '分');
            var p = posterFor(e);
            var t = document.createElement('div');
            t.id = 'tv-rem-toast';
            t.className = 'notranslate';
            t.setAttribute('translate', 'no');
            t.setAttribute('data-id', e.id);
            t.innerHTML = (p ? '<img src="' + p + '" alt="">' : '') + '<div><div class="tv-rt-h">' + esc(head) + '</div><div class="tv-rt-t">' + esc(e.short || e.title) + '</div><div class="tv-rt-s">' + esc((e.venue || '') + ' · ' + fmtTimeZ(e._t)) + '</div></div>';
            document.body.appendChild(t);
            toastTimer = setTimeout(toastHide, 12000);
          }
          function schedTick() {
            var r = remGet(), fired = {}, changed = false, now = Date.now();
            try { fired = JSON.parse(lsGet(SCHED_FIRED_KEY) || '{}') || {}; } catch (x) {}
            Object.keys(r).forEach(function(id) {
              var e = schedById(id);
              if (!e) return;
              var key = id + ':' + r[id];
              if (now >= e._t - r[id] * 60000 && now < e._t + 30 * 60000 && !fired[key]) { fired[key] = 1; changed = true; toastShow(e); }
            });
            if (changed) lsSet(SCHED_FIRED_KEY, JSON.stringify(fired));
          }
          setTimeout(schedTick, 4000);
          setInterval(schedTick, 20000);
          // Home page: the next show is the first tile of the first row (the app's own row, so the tile shares its look).
          // Home page (2.75.0): the next-live / live tile and the PPV tile sit on a row of their own under the banner, with
          // no heading; the first row of videos starts on the next line with only its videos. The row is a .tv-grid-row,
          // so Up/Down treat it like any other row. It is taken away whenever it has no tile left, so it never leaves a gap.
          function contentRow() { return document.querySelector('#tv-test-grid .tv-grid-row:not(#tv-live-row)'); }
          function liveRow(make) {
            var r = document.getElementById('tv-live-row');
            if (r || !make) return r;
            var first = contentRow();
            if (!first || !first.parentElement || !first.parentElement.parentNode) return null;
            var wrap = document.createElement('div');
            wrap.id = 'tv-live-wrap';
            wrap.style.cssText = 'margin-bottom:35px;';
            r = document.createElement('div');
            r.id = 'tv-live-row';
            r.className = 'tv-grid-row';
            r.style.cssText = 'display:flex; flex-direction:row; gap:24px; overflow-x:auto; scroll-behavior:smooth; padding:12px 10px; margin:0 -10px; align-items:flex-start;';
            wrap.appendChild(r);
            first.parentElement.parentNode.insertBefore(wrap, first.parentElement);
            return r;
          }
          function liveRowTidy() {
            var r = document.getElementById('tv-live-row');
            if (r && !r.querySelector('a.tv-card')) { var w = r.parentNode; if (w && w.parentNode) w.parentNode.removeChild(w); }
          }
          // 2.132.1: public builds (no show posters) leave out the next-live, after-that and PPV tiles: without the poster
          // art they were plain text boxes. A show that is live right now still gets its live card.
          function homePromoOff() { try { return !(AndroidHost.showPosters && AndroidHost.showPosters()); } catch (e) { return true; } }
          function ensureHomeTile() {
            if (!isHome() || homePromoOff()) return;
            if (!contentRow() || document.getElementById('tv-next-live')) return;
            var up = schedUpcoming().filter(function(e) { return !e.ppv; })[0];   // a pay-per-view show has its own tile
            if (!up) return;
            var row = liveRow(true);
            if (!row) return;
            row.insertBefore(nextTile(up, 'tv-next-live', T('NEXT LIVE', '\u6b21\u306e\u5927\u4f1a')), row.firstChild);
          }
          // 2.79.0: with no PPV tile to show, the slot beside the next-live tile shows the live show after it, same look.
          function ensureSecondTile() {
            var a = document.getElementById('tv-next-live-2');
            var firstEl = document.getElementById('tv-live-card') || document.getElementById('tv-next-live');
            var first = firstEl ? (firstEl.id === 'tv-live-card' ? schedUpcoming()[0] : schedById(firstEl.getAttribute('data-ev'))) : null;
            var e = null;
            if (isHome() && contentRow() && first && !ppvHomeEvent() && !homePromoOff())
              e = schedUpcoming().filter(function(x) { return !x.ppv && x.id !== first.id && x._t >= first._t; })[0] || null;
            if (!e) { if (a && a.parentNode) a.parentNode.removeChild(a); liveRowTidy(); return; }
            if (a && a.getAttribute('data-ev') === e.id && a.previousSibling === firstEl) return;
            if (a && a.parentNode) a.parentNode.removeChild(a);
            var row = liveRow(true);
            if (!row) return;
            row.insertBefore(nextTile(e, 'tv-next-live-2', T('AFTER THAT', '\u305d\u306e\u6b21')), firstEl.nextSibling);
          }
          function nextTile(up, id, label) {
            var p = posterFor(up), a = document.createElement('a');
            a.id = id;
            a.className = 'tv-card';
            a.tabIndex = 0;
            a.href = 'javascript:void(0)';
            a.setAttribute('translate', 'no');
            a.setAttribute('data-ev', up.id);
            var whenTxt = esc(fmtDay(up._t) + ' \u00b7 ' + fmtTimeZ(up._t));
            var tagTxt = esc(label + ' \u00b7 ' + T('in ', '\u3042\u3068') + schedLeft(up).toLowerCase());
            if (p) {
              // Private build: wide card, poster on the left, details beside it.
              a.style.cssText = 'flex:0 0 calc(50% - 12px); max-width:calc(50% - 12px); height:228px; background:#1a1a1a; border:2px solid #F4C242; border-radius:10px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:flex;';
              a.innerHTML = '<img src="' + p + '" alt="" style="flex:0 0 161px; width:161px; height:100%; object-fit:cover; object-position:top; display:block;">' +
                '<div style="padding:14px 18px; color:#fff; min-width:0; display:flex; flex-direction:column; justify-content:center; gap:4px; box-sizing:border-box;">' +
                '<div style="color:#F4C242; font-size:12px; font-weight:800; letter-spacing:1px;">' + tagTxt + '</div>' +
                '<div style="font-size:21px; font-weight:bold; line-height:1.2em; word-break:normal; overflow-wrap:normal;">' + esc(up.title) + '</div>' +
                '<div style="font-size:16px; font-weight:800; color:#F4C242;">' + whenTxt + '</div>' +
                '<div style="font-size:14px; color:#c9d2dc;">' + esc(up.venue || '') + '</div></div>';
            } else {
              // Public build: normal tile, countdown in place of artwork.
              a.style.cssText = 'flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); background:#1a1a1a; border:2px solid #F4C242; border-radius:8px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:block;';
              a.innerHTML = '<div style="width:100%; aspect-ratio:16/9; min-height:165px; background:linear-gradient(135deg,#2a2210,#11171E); display:flex; flex-direction:column; align-items:center; justify-content:center; gap:2px; box-sizing:border-box;">' +
                '<div style="color:#F4C242; font-size:12px; font-weight:800; letter-spacing:2px;">' + esc(label) + '</div>' +
                '<div style="color:#fff; font-size:44px; font-weight:800; line-height:1em;">' + esc(schedLeft(up)) + '</div>' +
                '<div style="color:#c9d2dc; font-size:14px;">' + whenTxt + '</div></div>' +
                '<div style="padding:12px 14px; color:#fff; font-size:15px; font-weight:bold; line-height:1.35em; box-sizing:border-box;"><div>' + esc(up.short || up.title) + '</div><div style="font-size:13px; font-weight:normal; color:#9aa6b4;">' + esc(up.venue || '') + '</div></div>';
            }
            return a;
          }
          // Home page: the pay-per-view show gets its own tile beside the next-live tile while it is worth showing:
          // on sale (or about to be), live, or in its replay window. Pressing it opens the show's details page.
          function ppvHomeEvent() {
            var rank = { live: 0, replay: 1, sale: 2, soon: 3 }, best = null;
            schedEvents().forEach(function(e) {
              var st = ppvState(e);
              if (rank[st] === undefined) return;
              if (!best || rank[st] < rank[ppvState(best)]) best = e;
            });
            return best;
          }
          function ensurePpvTile() {
            var a = document.getElementById('tv-ppv-home');
            var e = isHome() && contentRow() && !homePromoOff() ? ppvHomeEvent() : null;
            if (!e) { if (a && a.parentNode) a.parentNode.removeChild(a); liveRowTidy(); return; }
            var row = liveRow(true);
            if (!row) return;
            var st = ppvState(e), p = posterFor(e), key = e.id + ':' + st + ':' + (p ? 1 : 0) + ':' + (ppvBought(e.id) ? 1 : 0) + ':' + (ppvListed(e) ? 1 : 0);
            var anchor = document.getElementById('tv-live-card') || document.getElementById('tv-next-live');
            if (a && a.__k === key && a.parentNode === row) {
              var want = anchor ? anchor.nextSibling : row.firstChild;
              if (a !== want && a.previousSibling !== anchor) row.insertBefore(a, want);
              return;
            }
            if (!a) {
              a = document.createElement('a');
              a.id = 'tv-ppv-home';
              a.className = 'tv-card';
              a.tabIndex = 0;
              a.href = 'javascript:void(0)';
              a.setAttribute('translate', 'no');
            }
            a.setAttribute('data-ev', e.id);
            var ss = ppvMs(e.ppv.sale_end), price = ppvPrice(e.ppv), live = st === 'live';
            var tag = st === 'live' ? T('PPV · LIVE NOW', 'PPV · 開催中') : st === 'replay' ? T('PPV · REPLAY', 'PPV · 見逃し配信') : st === 'sale' ? T('PPV · ON SALE', 'PPV · 発売中') : T('PPV · ON SALE SOON', 'PPV · まもなく発売');
            var so = ppvMs(e.ppv.sale_start);
            var line = st === 'live' ? T('Watch live', 'ライブを見る') : st === 'replay' ? T('Watch until ', '視聴期限 ') + fmtMD(ppvReplayEnd(e)) + T('', 'まで') :
              st === 'soon' ? (!ppvListed(e) ? T('Not on Stagecrowd yet', 'Stagecrowd掲載前') : (price ? price + ' · ' : '') + (so ? T('Sale opens ', '発売開始 ') + fmtMD(so) : '')) :
              (price ? price + ' · ' : '') + (ss ? T('Sale ends ', '販売終了 ') + fmtMD(ss) + T('', '') : '');
            var when = esc(fmtDay(e._t) + ' · ' + fmtTimeZ(e._t));
            var col = live ? '#D62839' : '#7B5CFF';
            if (p) {
              a.style.cssText = 'flex:0 0 calc(50% - 12px); max-width:calc(50% - 12px); height:228px; background:#1a1a1a; border:2px solid ' + col + '; border-radius:10px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:flex;';
              a.innerHTML = '<img src="' + p + '" alt="" style="flex:0 0 161px; width:161px; height:100%; object-fit:cover; object-position:top; display:block;">' +
                '<div style="padding:14px 18px; color:#fff; min-width:0; display:flex; flex-direction:column; justify-content:center; gap:4px; box-sizing:border-box;">' +
                '<div style="color:' + (live ? '#ff6b78' : '#b6a4ff') + '; font-size:12px; font-weight:800; letter-spacing:1px;">' + esc(tag) + '</div>' +
                '<div style="font-size:21px; font-weight:bold; line-height:1.2em; word-break:normal; overflow-wrap:normal;">' + esc(e.title) + '</div>' +
                '<div style="font-size:16px; font-weight:800; color:#F4C242;">' + when + '</div>' +
                '<div style="font-size:14px; color:#c9d2dc;">' + esc(line) + '</div></div>';
            } else {
              a.style.cssText = 'flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); background:#1a1a1a; border:2px solid ' + col + '; border-radius:8px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:block;';
              a.innerHTML = '<div style="width:100%; aspect-ratio:16/9; min-height:165px; background:linear-gradient(135deg,#1c1740,#11171E); display:flex; flex-direction:column; align-items:center; justify-content:center; gap:4px; box-sizing:border-box; padding:8px;">' +
                '<div style="color:' + (live ? '#ff6b78' : '#b6a4ff') + '; font-size:12px; font-weight:800; letter-spacing:2px;">' + esc(tag) + '</div>' +
                '<div style="color:#fff; font-size:20px; font-weight:800; line-height:1.15em; text-align:center;">' + esc(e.short || e.title) + '</div>' +
                '<div style="color:#c9d2dc; font-size:14px;">' + esc(line) + '</div></div>';
            }
            a.__k = key;
            row.insertBefore(a, anchor ? anchor.nextSibling : row.firstChild);
          }
          // ---- Live card: the "next live" tile and the stream's own card on the site, combined into one
          // 16:9 tile from 60 minutes before the show until 3 hours after the start.
          // Live only if the site's card is tagged [LIVE] AND matches this scheduled show (name or JST date);
          // "LIVE" is shown once the player reports play (or 15 minutes after the start), otherwise "STARTING".
          var LIVE_DEBUG = false, LIVE_SOON_MS = 60 * 60000, LIVE_END_MS = 3 * 3600000, LIVE_ASSUME_MS = 15 * 60000;
          var MON_EN = ['January','February','March','April','May','June','July','August','September','October','November','December'];
          if (window.__tvSub) window.__tvSub('mSched');
          (function() {
            var st = document.createElement('style');
            st.textContent = '@keyframes tvLivePulse{0%,100%{opacity:1}50%{opacity:.3}} #tv-live-card:focus, #tv-next-live:focus, #tv-next-live-2:focus, #tv-ppv-home:focus{transform:none !important; border-color:transparent !important;}';
            (document.head || document.documentElement).appendChild(st);
          })();
          function liveCardMatches(e, txt) {
            if (!/[\[【]\s*LIVE/i.test(txt)) return false;
            var n = txt.toLowerCase().replace(/[^a-z0-9]/g, '');
            var sh = String(e.short || '').toLowerCase().replace(/[^a-z0-9]/g, '');
            if (sh && n.indexOf(sh) !== -1) return true;
            var j = new Date(e._t + 9 * 3600000), m = j.getUTCMonth() + 1, d = j.getUTCDate();
            var re = new RegExp(MON_EN[m - 1] + '\\s*' + d + '(st|nd|rd|th)?\\b|(^|\\D)' + m + '\\s*[\\/\\u30fb]\\s*' + d + '(\\D|$)|' + m + '\\u6708\\s*' + d + '\\u65e5', 'i');
            return re.test(txt);
          }
          function liveCardFind(e, row) {
            var cards = row.querySelectorAll('a.tv-card');
            for (var i = 0; i < cards.length; i++) {
              var c = cards[i];
              if (c.id === 'tv-next-live' || c.id === 'tv-next-live-2' || c.id === 'tv-live-card') continue;
              if (liveCardMatches(e, c.textContent || '')) return c;
            }
            return null;
          }
          function liveConfirmed(e, id) {
            try {
              var c = JSON.parse(lsGet('tvLiveConfirmV1') || 'null');
              return !!(c && c.id === id && c.t >= e._t - 5 * 60000);
            } catch (x) { return false; }
          }
          function liveStateOf(e, id) {
            var ms = e._t - Date.now();
            if (liveConfirmed(e, id)) return 'live';   // the player is playing (it can start a few minutes before the listed time)
            if (ms > 0) return 'soon';
            return -ms >= LIVE_ASSUME_MS ? 'live' : 'starting';
          }
          function liveRender(a, e, id, bg) {
            var st = liveStateOf(e, id), ms = e._t - Date.now(), mins = Math.max(0, Math.round(Math.abs(ms) / 60000));
            // Only redraw when something the tile shows has changed (state, the minute, or the poster arriving).
            var key = st + ':' + (st === 'soon' ? schedLeft(e) : mins) + ':' + (posterFor(e) ? 1 : 0);
            if (a.__k === key) return key;
            var chip, pill;
            if (st === 'soon') {
              chip = '<span style="background:#F4C242; color:#111; font-weight:900; font-size:15px; letter-spacing:1px; padding:6px 12px; border-radius:6px;">' + esc(T('STARTS IN ', '開始まで') + schedLeft(e)) + '</span>';
              pill = T('NEXT LIVE', '次の大会');
            } else if (st === 'starting') {
              chip = '<span style="background:#F4C242; color:#111; font-weight:900; font-size:15px; letter-spacing:1px; padding:6px 12px; border-radius:6px;">' + esc(T('STARTING', 'まもなく')) + '</span>';
              pill = T('Stream not up yet', '配信準備中');
            } else {
              chip = '<span style="background:#D62839; color:#fff; font-weight:900; font-size:15px; letter-spacing:1px; padding:6px 12px; border-radius:6px; display:inline-flex; align-items:center; gap:8px;"><span style="width:9px; height:9px; border-radius:5px; background:#fff; animation:tvLivePulse 1.4s infinite;"></span>LIVE</span>';
              pill = ms > 0 ? T('Stream is up', '配信中') : T('Started ', '') + mins + T(' min ago', '分前に開始');
            }
            var p = posterFor(e);
            var dbg = LIVE_DEBUG ? '<div style="color:#9aa6b4; font-size:11px; margin-top:2px;">state=' + st + ' · card=' + esc(id) + ' · confirmed=' + (liveConfirmed(e, id) ? 'yes' : 'no') + ' · t' + (ms > 0 ? '-' : '+') + mins + 'm</div>' : '';
            a.style.borderColor = st === 'live' ? '#D62839' : '#F4C242';
            a.innerHTML = '<div style="position:absolute; left:14px; top:14px; display:flex; align-items:center; gap:10px;">' + chip +
              '<span style="background:rgba(10,13,18,0.82); color:#fff; font-size:15px; font-weight:800; padding:6px 12px; border-radius:6px;">' + esc(pill) + '</span></div>' +
              '<div style="position:absolute; left:0; right:0; bottom:0; padding:60px 20px 16px 20px; background:linear-gradient(rgba(10,13,18,0), rgba(10,13,18,0.96) 60%); display:flex; gap:16px; align-items:flex-end; box-sizing:border-box;">' +
              (p ? '<img src="' + p + '" alt="" style="flex:0 0 auto; width:70px; height:98px; object-fit:cover; object-position:top; border-radius:6px; border:1px solid #2A323C; display:block;">' : '') +
              '<div style="min-width:0; display:flex; flex-direction:column; gap:3px; color:#fff;">' +
              '<div style="font-size:22px; font-weight:bold; line-height:1.2em;">' + esc(e.title) + '</div>' +
              '<div style="font-size:15px; font-weight:800; color:#F4C242;">' + esc(fmtDay(e._t) + ' · ' + fmtTimeZ(e._t)) + ' <span style="color:#c9d2dc; font-weight:normal;">· ' + esc(e.venue || '') + '</span></div>' + dbg + '</div></div>';
            a.__k = key;
            return key;
          }
          // The row is top-aligned while the big tile is shown, so the View All tile no longer stretches: give it the height of a neighbour.
          function liveFixViewAll(row, on) {
            var cards = row.querySelectorAll('a.tv-card'), va = null, ref = null;
            for (var i = 0; i < cards.length; i++) {
              var c = cards[i];
              if (c.id === 'tv-live-card' || c.id === 'tv-next-live') continue;
              if (/View All|\u3059\u3079\u3066\u898b\u308b/.test(c.textContent || '') && (c.textContent || '').length < 20) va = c;
              else if (!ref) ref = c;
            }
            if (va) va.style.height = (on && ref && ref.offsetHeight) ? ref.offsetHeight + 'px' : '';
          }
          function liveRevert(a, row) {
            // the site's own card goes back to the front of the row it came from (2.75.0: the tile is on its own row)
            var home = a.__cardRow || row;
            if (a.__card && home && !a.__card.parentNode) home.insertBefore(a.__card, home.firstChild);
            if (a.parentNode) a.parentNode.removeChild(a);
            if (home) { home.style.alignItems = ''; liveFixViewAll(home, false); }
            liveRowTidy();
          }
          // Returns true while the combined tile is on screen (the plain next-live tile then stays away).
          function ensureLiveCard() {
            if (!isHome()) return false;
            var row = contentRow();
            if (!row) return false;
            var a = document.getElementById('tv-live-card');
            var up = schedUpcoming()[0];
            var ms = up ? up._t - Date.now() : 0;
            var inWin = !!up && ms <= LIVE_SOON_MS && ms > -LIVE_END_MS;
            if (!inWin) { if (a) liveRevert(a, row); return false; }
            if (!a) {
              var card = liveCardFind(up, row);
              if (!card) return false;
              var d = card.querySelector('div'), b = d ? (d.style.backgroundImage || getComputedStyle(d).backgroundImage) : '', m = b && b.match(/url\(['"]?(.*?)['"]?\)/);
              var im = card.href.match(/\/contents\/(\d+)/);
              a = document.createElement('a');
              a.id = 'tv-live-card';
              a.className = 'tv-card';
              a.tabIndex = 0;
              a.href = card.href;
              a.setAttribute('translate', 'no');
              a.__card = card;
              a.__id = im ? im[1] : '';
              a.__bg = m && m[1] ? m[1] : '';
              a.style.cssText = 'flex:0 0 calc(50% - 12px); max-width:calc(50% - 12px); aspect-ratio:16/9; position:relative; border:2px solid #F4C242; border-radius:10px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:block; background:#1a1a1a center/cover no-repeat' + (a.__bg ? ' url(' + a.__bg + ')' : '') + ';';
              try { lsSet('tvLiveCardV1', a.__id); lsSet('tvLiveCardEvV1', JSON.stringify({ id: a.__id, ev: up.id })); } catch (x) {}
              var old = document.getElementById('tv-next-live');
              if (old && old.parentNode) old.parentNode.removeChild(old);
              var lr = liveRow(true);
              if (!lr) return false;
              a.__cardRow = row;
              row.removeChild(card);
              lr.insertBefore(a, lr.firstChild);
              a.__k = '';
            }
            var k = liveRender(a, up, a.__id, a.__bg);
            return true;
          }
          function liveTick() { if (!ensureLiveCard()) ensureHomeTile(); ensurePpvTile(); ensureSecondTile(); }
          // 3.6.13: not while the app's scripts are still going in: the tiles read sizes from the page, which made the
          // browser lay out the whole home page there and then (2.0 s of a cold start, page_ready menu_top mLive)
          function liveReady() { return window.__tvInjectedAll === true; }
          setInterval(function() { if (liveReady() && !(window.__tvRest && window.__tvRest())) liveTick(); }, 1500);
          // 3.6.9: the home grid calls this as soon as it is drawn; and once the scripts are all in, for a grid already there
          window.__tvLiveTick = function() { if (liveReady()) liveTick(); };
          (function() {
            // 3.6.15: its first run timed in parts (page_ready menu_top): the schedule read (lSched), the first date and
            // time formatting (lIntl), the tiles themselves (lTiles). 3.6.12's 2 s for this part read no sizes from the page.
            var go = function() {
              if (go.done) return;
              go.done = true;
              if (!document.getElementById('tv-test-grid')) return;
              try {
                if (window.__tvSub) { window.__tvSubT = performance.now(); schedEvents(); window.__tvSub('lSched'); fmtDay(Date.now()); fmtTimeZ(Date.now()); window.__tvSub('lIntl'); }
                liveTick();
                if (window.__tvSub) window.__tvSub('lTiles');
              } catch (e) {}
            };
            if (liveReady()) setTimeout(go, 0); else (window.__tvAfterInject = window.__tvAfterInject || []).push(go);
            setTimeout(go, 8000);   // in case the last script never comes
          })();
          function absUrl(p) { return /^https?:/.test(p) ? p : (BASE + p); }
          // Match types: the same grouped list as the filter bar (assets/match_types.json). Choosing one opens a keyword
          // search with the type remembered ("tvmt"), and the filter bar's script tells similar titles apart.
          function matchTypeGroups() {
            try { var d = JSON.parse(AndroidHost.matchTypesJson()); return (d && d.groups) || []; } catch (e) { return []; }
          }
          // private builds: q[type]=single leaves out sets (whole shows) from the searches the menu opens
          function singleOnly() { try { return AndroidHost.categoriesOn && AndroidHost.categoriesOn() ? '&q%5Btype%5D=single' : ''; } catch (e) { return ''; } }
          // 2.128.0: your build lists a match type from the index (every match is logged): /mypage?tvscope=mt.
          function scopeMenus() { try { return !!(AndroidHost.scopeOn && AndroidHost.scopeOn()); } catch (e) { return false; } }   // 2.132.0: wherever StarScope is on
          function matchTypePath(x) {
            if (scopeMenus() && x.id) return '/mypage?tvscope=mt&a=' + encodeURIComponent(x.id) + '&n=' + encodeURIComponent(isJa() && x.ja ? x.ja : x.name);
            return '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(x.search) + '&activetab=contents&page=1&tvb=&tvmt=' + encodeURIComponent(x.id) + singleOnly();
          }
          function matchTypeRows() {
            var out = [];
            matchTypeGroups().forEach(function(g) { (g.items || []).forEach(function(x) { out.push([x.name, matchTypePath(x), x.ja || x.name]); }); });
            return out;
          }
          // Championships: grouped (Stardom / New Japan / Other Promotions) from assets/championships.json, the same list as
          // the Championship filter. Entries with a "path" open the site's own category page; the rest open a keyword
          // search with the championship remembered ("tvch"), and the filter bar's script narrows the results.
          function champGroups() {
            try { var d = JSON.parse(AndroidHost.championshipsJson()); return (d && d.groups) || []; } catch (e) { return []; }
          }
          // Titles with a lineage file (assets/lineage/<id>.json) open their lineage page.
          var LN_HAS = {};
          function hasLineage(id) {
            if (!(id in LN_HAS)) { try { LN_HAS[id] = AndroidHost.lineageHas ? !!AndroidHost.lineageHas(id) : !!AndroidHost.lineageJson(id); } catch (e) { LN_HAS[id] = false; } }
            return LN_HAS[id];
          }
          // 2.128.0: in your build a title with no lineage page lists its matches from the index by its title tag.
          var CHAMP_TAG = { any: '*any', other: '*other', cmll: 'cmll-japan', pop: 'pop', regina: 'regina', roh: 'roh-women', sendai: 'sendai-world', swa: 'swa-world' };
          function champPath(x) {
            if (x.id && x.id !== 'any' && x.id !== 'other' && hasLineage(x.id)) return '/mypage?tvch=' + encodeURIComponent(x.id);
            if (x.id && CHAMP_TAG[x.id] && scopeMenus()) return '/mypage?tvscope=ti&a=' + encodeURIComponent(CHAMP_TAG[x.id]) + '&n=' + encodeURIComponent(isJa() && x.ja ? x.ja : x.name);
            if (x.path) return x.path;
            if (x.category && singleOnly()) return '/contents/search?q%5Bkeyword%5D=&q%5Bcategory_id%5D=' + encodeURIComponent(x.category) + '&activetab=contents&page=1&tvb=&tvch=' + encodeURIComponent(x.id) + singleOnly();
            return '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(x.search) + '&activetab=contents&page=1&tvb=&tvch=' + encodeURIComponent(x.id) + singleOnly();
          }
          var CHAMPS_OLD = [
            ['Any championship match', '/contents/search?q%5Bkeyword%5D=Championship&activetab=contents&page=1&tvb=&tvch=any', 'すべての王座戦'],
            ['Artist of Stardom', '/contents/search?q%5Bkeyword%5D=Artist%20of%20Stardom&activetab=contents&page=1&tvb=&tvch=artist', 'アーティスト・オブ・スターダム'],
            ['Future of Stardom', '/contents/search?q%5Bkeyword%5D=Future%20of%20Stardom&activetab=contents&page=1&tvb=&tvch=future', 'フューチャー・オブ・スターダム'],
            ['Goddess of Stardom', '/contents/search?q%5Bkeyword%5D=Goddess%20of%20Stardom&activetab=contents&page=1&tvb=&tvch=goddess', 'ゴッデス・オブ・スターダム'],
            ['High Speed', '/contents/category/high_speed', 'ハイスピード'],
            ["IWGP Women's", '/contents/category/iwgp', 'IWGP女子'],
            ['NEW BLOOD Tag Team', '/contents/search?q%5Bkeyword%5D=NEW%20BLOOD&activetab=contents&page=1&tvb=&tvch=newblood', 'NEW BLOOD タッグ'],
            ['Wonder of Stardom', '/contents/category/wonder-sd', 'ワンダー・オブ・スターダム'],
            ['World of Stardom', '/contents/category/world-sd', 'ワールド・オブ・スターダム'],
            ['Other title matches', '/contents/search?q%5Bkeyword%5D=Title%20Match&activetab=contents&page=1&tvb=&tvch=other', 'その他のタイトルマッチ']
          ];
          var CHAMPS = [];
          if (window.__tvSub) window.__tvSub('mLive');
          champGroups().forEach(function(g) { (g.items || []).forEach(function(x) { CHAMPS.push([x.name, champPath(x), x.ja || x.name]); }); });
          if (!CHAMPS.length) CHAMPS = CHAMPS_OLD;
          var FAVS = [
            ['Overview', '/mypage?tvfav=1', '一覧'],
            ['Favorite Wrestlers', '/mypage?tvfav=wrestlers', 'お気に入り選手'],
            ['Watch Later', '/mypage?tvfav=later', 'あとで見る'],
            ['Recently Watched', '/mypage?tvrecent=1', '最近視聴した動画'],
            ['Playlists', '/mypage?tvfav=plall', 'プレイリスト'],
            ['Favorite Matches', '/mypage?tvfav=m', 'お気に入りの試合'],
            ['Favorite Shows', '/mypage?tvfav=s', 'お気に入りの大会'],
            ['Favorite Videos', '/mypage/favorites', 'お気に入り動画']
          ];
          var COMMUNITY = [
            ['Most Watched', '/contents/search?s=pc&o=d&activetab=contents&page=1', '再生数の多い動画'],
            ['Most Favorited', '/contents/search?s=fc&o=d&activetab=contents&page=1', 'お気に入り数の多い動画']
          ];
          // Years > Era Test: the Eras page (assets/eras.json), drawn by the page script that reads "tvera".
          var ERA_TEST = ['All Years & Eras', '/contents/search?q%5Bkeyword%5D=Stardom&activetab=contents&page=1&tvera=0', 'すべての年と時代'];
          function yearsList() {
            var out = [];
            for (var y = new Date().getFullYear(); y >= 2011; y--) {
              out.push([String(y), window.__tvYearUrl ? window.__tvYearUrl(y) : '/contents/category/' + (y === 2020 ? '_2020' : y), String(y)]);   // the site's 2020 page is "_2020"; a StarScope complete year opens its Shows (2.101.0)
            }
            return out;
          }
          // [English name, Japanese name]
          var CURRENT_W = [['AZM', 'AZM'], ['Fuwa Chan', 'フワちゃん'], ['Hanan', '羽南'], ['Hazuki', '葉月'], ['Hime Yuria', '姫ゆりあ'], ['Hina', '妃南'], ['Kiyoka Kotatsu', '虎龍清花'], ['Maki Itoh', '伊藤麻希'], ['Natsupoi', 'なつぽい'], ['Rina', '吏南'], ['Sakura Aya', 'さくらあや'], ['Saori Anou', '安納サオリ'], ['Saya Iida', '飯田沙耶'], ['Saya Kamitani', '上谷沙弥'], ['Sayaka Kurara', '玖麗さやか'], ['Starlight Kid', 'スターライト・キッド'], ['Suzu Suzuki', '鈴季すず'], ['Syuri', '朱里'], ['Tomoka Inaba', '稲葉ともか'], ['Utami Hayashishita', '林下詩美']];
          var PAST_W = [['Giulia', 'ジュリア'], ['Hana Kimura', '木村花'], ['Io Shirai', '紫雷イオ'], ['Jamie Hayter', 'ジェイミー・ヘイター'], ['Jungle Kyona', 'ジャングル叫女'], ['Kairi', 'カイリ・セイン'], ['Kris Wolf', 'クリス・ウルフ'], ['Mariah May', 'マライア・メイ'], ['Mayu Iwatani', '岩谷麻優'], ['Mina Shirakawa', '白川未奈'], ['Saki Kashima', '鹿島沙希'], ['Sareee', 'Sareee'], ['Takumi Iroha', '彩羽匠'], ['Tam Nakano', '中野たむ'], ['Thekla', 'テクラ'], ['Toni Storm', 'トニー・ストーム']];
          var SEARCH_AS = { 'Kairi': 'KAIRI' };   // what to search for when the shown name is not what the site knows
          // The past list comes from the app's past_wrestlers.json (with the roster file's changes); the list above is
          // only used if that can't be read.
          try {
            var pwj = JSON.parse(AndroidHost.pastWrestlersJson());
            if (pwj && pwj.past && pwj.past.length) PAST_W = pwj.past.map(function(m) {
              if (m.search && m.search !== m.name) SEARCH_AS[m.name] = m.search;
              return [m.name, m.ja || m.name];
            });
          } catch (e) {}
          // A wrestler's page: the app-drawn page (/mypage?tvwr=; private 2.46.1, every build 2.47.0).
          function wrPath(key) { return '/mypage?tvwr=' + encodeURIComponent(key); }
          function searchPath(name) { return wrPath(SEARCH_AS[name] || name); }
          // The Factions entries come from the app's factions.json: [name, address of its page, name].
          function factionRows() {
            var out = [], old = [];
            try {
              var d = JSON.parse(AndroidHost.factionsJson());
              (d.factions || []).forEach(function(f) {
                if (!f.members || !f.members.length) return;
                (f.former ? old : out).push([f.former ? f.name + ' (former)' : f.name, '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(f.home === false ? f.members[0].search : (f.search || f.name)) + '&tvfaction=' + encodeURIComponent(f.id) + singleOnly(), f.name]);
              });
            } catch (e) {}
            return out.concat(old);
          }
          // "Current Wrestlers": everyone listed in the app's factions.json, once each, in alphabetical order.
          var JA_NAMES = {};
          CURRENT_W.concat(PAST_W).forEach(function(n) { JA_NAMES[n[0]] = n[1]; });
          // a faction member's own "ja" (from factions.json or the roster file) wins
          try { (JSON.parse(AndroidHost.factionsJson()).factions || []).forEach(function(f) { (f.members || []).forEach(function(m) { if (m && m.name && m.ja) JA_NAMES[m.name] = m.ja; }); }); } catch (e) {}
          function currentWrestlers() {
            var seen = {}, out = [];
            try {
              var d = JSON.parse(AndroidHost.factionsJson());
              (d.factions || []).forEach(function(f) {
                if (f.former) return;   // a former faction's notable members are not all current wrestlers
                (f.members || []).forEach(function(m) {
                  if (m && m.name && !seen[m.name]) { seen[m.name] = 1; out.push([m.name, m.search || m.name, JA_NAMES[m.name] || m.name]); }
                });
              });
            } catch (e) {}
            if (!out.length) return wrestlers(CURRENT_W);
            out.sort(function(a, b) { var x = a[0].toLowerCase(), y = b[0].toLowerCase(); return x < y ? -1 : (x > y ? 1 : 0); });
            return out.map(function(m) { return [m[0], wrPath(m[1]), m[2]]; });
          }
          // "Past": the past-wrestlers list plus the members of former factions who are not current wrestlers.
          function pastWrestlers() {
            var have = {}, out = [];
            currentWrestlers().forEach(function(r) { have[r[0].toLowerCase()] = 1; });
            wrestlers(PAST_W).forEach(function(r) { have[r[0].toLowerCase()] = 1; out.push(r); });
            try {
              var d = JSON.parse(AndroidHost.factionsJson());
              (d.factions || []).forEach(function(f) {
                if (!f.former) return;
                (f.members || []).forEach(function(m) {
                  if (m && m.name && !have[m.name.toLowerCase()]) { have[m.name.toLowerCase()] = 1; out.push([m.name, wrPath(m.search || m.name), JA_NAMES[m.name] || m.name]); }
                });
              });
            } catch (e) {}
            // Private builds (2.59.3): everyone the match index knows who is not a current wrestler (past and guest
            // names added through StarScope), from the logger's saved library on this TV.
            try {
              if (AndroidHost.videoIndexOn && AndroidHost.videoIndexOn()) {
                var lib = (JSON.parse(localStorage.getItem('tvVixLibV3') || 'null') || {}).lib || {};
                (lib.talent || []).forEach(function(t) {
                  if (!t || !t.en || t.st === 'current' || have[t.en.toLowerCase()] || (t.s && have[String(t.s).toLowerCase()])) return;
                  have[t.en.toLowerCase()] = 1;
                  out.push([t.en, wrPath(t.s || t.en), t.ja || t.en]);
                });
              }
            } catch (e) {}
            return out;
          }
          function wrestlers(list) { return list.map(function(n) { return [n[0], searchPath(n[0]), n[1]]; }); }
          var HINT_KEY = 'tvMenuHintV1';
          var REOPEN_KEY = 'tvMenuReopenV1';

          function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
          function T(en, ja) { return isJa() ? ja : en; }
          function isHome() { return path0 === '/' || path0 === '/index.html' || path0 === ''; }
          function isDetail() { return /^\/(set\/[0-9]+\/)?contents\/[0-9]+/.test(path0); }
          function lsGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
          function lsSet(k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
          function esc(t) { return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }

          if (window.__tvSub) window.__tvSub('mNames');
          var st = document.createElement('style');
          st.id = 'tv-sm-style';
          st.textContent = [
            '#tv-sm-scrim{position:fixed;left:0;top:0;right:0;bottom:0;background:rgba(5,8,12,.66);z-index:99998;opacity:0;pointer-events:none;transition:opacity .18s;}',
            'html.tv-sm-open #tv-sm-scrim{opacity:1;}',
            '#tv-sm{position:fixed;left:0;top:0;bottom:0;width:430px;box-sizing:border-box;background:#0F151C !important;border-right:1px solid #222b36;z-index:99999;transform:translateX(-104%);transition:transform .18s;padding:18px 24px 18px 24px;display:flex;flex-direction:column;font-family:Arial,Helvetica,sans-serif;color:#fff;}',
            'html.tv-sm-open #tv-sm{transform:none;}',
            '#tv-sm, #tv-sm *{word-break:normal !important;overflow-wrap:normal !important;hyphens:none !important;}',
            '#tv-sm .tv-sm-item > span{white-space:normal;min-width:0;padding-right:8px;line-height:1.25;}',
            '#tv-sm .tv-sm-list{flex:1 1 auto;overflow-y:auto;min-height:0;margin:4px 0 8px 0;padding:2px 0;scrollbar-width:none;display:flex;flex-direction:column;}',
            // Spare height is shared evenly above, between and below the entries, so they fill the height between the
            // search box and the language toggle (auto margins are 0 when the list is full, so it still scrolls from the top).
            // 2.131.1: back to this after 2.131.0 grouped them in the middle, which left the area looking empty.
            '#tv-sm .tv-sm-list > *{margin-top:auto !important;}',
            '#tv-sm .tv-sm-list > *:last-child{margin-bottom:auto !important;}',
            '#tv-sm .tv-sm-logorow{margin:0;padding:4px 0;}',
            '#tv-sm .tv-sm-list::-webkit-scrollbar{display:none;}',
            '#tv-sm .tv-sm-item{display:flex !important;align-items:center;justify-content:space-between;min-height:52px;padding:0 14px;font-size:28px;font-weight:600;color:#ffffff !important;background:transparent !important;border:3px solid transparent !important;border-radius:8px;box-sizing:border-box;text-decoration:none !important;cursor:pointer;outline:none !important;margin:1px 0;width:100%;}',
            '#tv-sm .tv-sm-item:focus{border-color:#F4C242 !important;background:#172029 !important;}',
            '#tv-sm *:focus, #tv-sm-shelf *:focus{box-shadow:none !important;outline:none !important;}',
            '#tv-sm .tv-sm-sub{font-size:23px;font-weight:500;color:#c9d2dc !important;min-height:42px;}',
            '#tv-sm .tv-sm-subs{margin-left:24px;padding-left:10px;border-left:2px solid #2a323c;display:none;}',
            '#tv-sm .tv-sm-grp.tv-sm-expanded > .tv-sm-subs{display:block;}',
            '#tv-sm .tv-sm-grp.tv-sm-expanded > .tv-sm-item{color:#F4C242 !important;}',
            '#tv-sm .tv-sm-grp.tv-sm-expanded > .tv-sm-item .tv-sm-chev{transform:rotate(90deg);}',
            '#tv-sm .tv-sm-chev{flex:0 0 auto;transition:transform .12s;}',
            '#tv-sm .tv-sm-toprow{display:flex;flex:none;gap:10px;align-items:stretch;}#tv-sm .tv-sm-toprow > .tv-sm-search{flex:1 1 auto;min-width:0;width:auto;}',
            '#tv-sm .tv-sm-ask{flex:0 0 60px;width:60px !important;padding:0 !important;justify-content:center !important;background:#172029 !important;border:1px solid #2a323c !important;}#tv-sm .tv-sm-ask:focus{border:3px solid #F4C242 !important;}',
            '#tv-sm .tv-sm-search{gap:12px;justify-content:flex-start;background:#172029 !important;border:1px solid #2a323c !important;padding:0 14px;}',
            '#tv-sm .tv-sm-search:focus-within{border:3px solid #F4C242 !important;padding:0 12px;}',
            '#tv-sm .tv-sm-search input{flex:1 1 auto;min-width:0;height:46px;background:transparent !important;border:0 !important;outline:none !important;color:#ffffff !important;font-size:22px;font-family:inherit;padding:0;}',
            '#tv-sm .tv-sm-mic{flex:0 0 auto;width:44px;height:44px;display:flex;align-items:center;justify-content:center;pointer-events:none;}',
            '#tv-sm .tv-sm-formhost{flex:1 1 auto;min-width:0;display:block;}',
            '#tv-sm .tv-sm-formhost form, #tv-sm .tv-sm-formhost .input-group{display:block !important;width:100% !important;max-width:none !important;min-width:0 !important;flex:1 1 auto !important;height:46px !important;margin:0 !important;padding:0 !important;background:transparent !important;border:0 !important;}',
            '#tv-sm .tv-sm-formhost input[type="text"], #tv-sm .tv-sm-formhost input.form-control, #tv-sm .tv-sm-formhost input[name="q[keyword]"]{display:block !important;width:100% !important;height:46px !important;padding:0 !important;margin:0 !important;background:transparent !important;border:0 !important;border-radius:0 !important;outline:none !important;box-shadow:none !important;color:#ffffff !important;font-size:22px !important;font-family:inherit !important;}',
            '#tv-sm .tv-sm-formhost input[type="submit"], #tv-sm .tv-sm-formhost button, #tv-sm .tv-sm-formhost .input-group-btn, #tv-sm .tv-sm-formhost .input-group-append{display:none !important;}',
            '#tv-sm .tv-sm-home{justify-content:flex-start;gap:18px;margin:0;min-height:48px;}',
            '#tv-sm .tv-sm-home img{max-height:36px;width:auto;object-fit:contain;}',
            '#tv-sm .tv-sm-home .tv-sm-chev{margin-left:auto;}',
            '#tv-sm-shelf{position:fixed;z-index:100000;box-sizing:border-box;left:430px;padding:16px 18px;border-radius:0 14px 14px 0;background:#121922;border:2px solid #2a323c;border-left:4px solid #F4C242;color:#ffffff;font-family:Arial,Helvetica,sans-serif;overflow-y:auto;scrollbar-width:none;}',
            '#tv-sm-shelf::-webkit-scrollbar{display:none;}',
            '#tv-sm-shelf .tv-sm-fi{break-inside:avoid;}',
            '#tv-sm-shelf .tv-shl-t{font-size:13px;letter-spacing:1px;font-weight:700;color:#9aa6b4;margin:0 0 10px 0;}',
            '#tv-sm-shelf .tv-shl-grid{display:grid;gap:2px 8px;}',
            '#tv-sm-shelf .tv-shl-h{padding:4px 6px 6px 6px;font-size:13px;line-height:15px;font-weight:700;color:#F4C242;white-space:nowrap;}',
            '#tv-sm-shelf .tv-shl-blk{margin:0 0 12px 0;min-width:0;}',
            '#tv-sm-shelf .tv-shl-top{margin:0 0 12px 0;}',
            '#tv-sm-shelf .tv-shl-top .tv-sm-fi{font-size:19px;padding:9px 12px;}',
            '#tv-sm-shelf .tv-shl-g2{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:2px 10px;}',
            '#tv-sm-shelf .tv-shl-cols{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 10px;align-items:start;}',   // same two columns as the Stardom card grid
            '#tv-sm-shelf .tv-shl-wtabs{display:inline-flex;gap:2px;margin:0 0 10px 0;padding:3px;border:2px solid #2a323c;border-radius:20px;background:#0f151c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-wtab{display:flex;align-items:center;gap:8px;font-size:17px;font-weight:700;padding:6px 20px;margin:0;border-radius:20px;border:3px solid transparent;background:transparent;color:#9aa6b4 !important;}',
            '#tv-sm-shelf .tv-shl-wtab svg{flex:none;}',
            '#tv-sm-shelf .tv-shl-wtab .tv-wtab-n{font-size:14px;opacity:.75;}',
            '#tv-sm-shelf .tv-sm-fi.tv-wr-n{display:flex;align-items:center;justify-content:space-between;gap:6px;}',
            '#tv-sm-shelf .tv-wr-l{min-width:0;}',
            '#tv-sm-shelf .tv-wr-c{flex:none;display:flex;align-items:center;gap:3px;font-size:12px;font-weight:700;color:#9aa6b4;}',
            '#tv-sm-shelf .tv-wr-c.tv-wr-cc{color:#F4C242;}',
            // 2.118.1: the favorite star sits on the name, as on every other row (on the row itself the flex layout pushed it apart)
            '#tv-sm-shelf .tv-sm-fi.tv-wr-n.tv-fav-on::before{content:none;}',
            '#tv-sm-shelf .tv-wr-n.tv-fav-on .tv-wr-l::before{content:"\\2605  ";color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-wtab.tv-wtab-on{background:#FFB347 !important;color:#1A1A1A !important;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-wtab:focus{border-color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-wl .tv-sm-fi{font-size:15px;padding:5px 8px;margin:0;}',
            '#tv-sm-shelf .tv-shl-cf{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:0 20px;align-items:start;}',
            '#tv-sm-shelf .tv-shl-cg{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:4px 10px;}',
            '#tv-sm-shelf .tv-shl-nc{display:flex;flex-direction:column;gap:4px;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-ft{display:flex;align-items:center;gap:12px;padding:6px 10px;margin:0;background:#161f2a;border-color:#2a323c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-ft:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-fi{flex:0 0 auto;width:110px;height:60px;object-fit:contain;display:flex;align-items:center;justify-content:center;border-radius:6px;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-plate{background:#0f151c;border:2px solid #2a323c;box-sizing:border-box;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-fx{min-width:0;display:flex;flex-direction:column;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-ft1{font-size:17px;font-weight:700;line-height:1.15;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-ft2{font-size:14px;font-weight:600;color:#c9d2dc;margin-top:3px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
            '#tv-sm-shelf .tv-shl-ft .tv-shl-ft3{font-size:12px;font-weight:700;color:#F4C242;margin-top:3px;white-space:nowrap;}',
            '#tv-sm-shelf .tv-shl-mcols{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:0 18px;align-items:start;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-mt{display:flex;align-items:center;gap:12px;padding:2px 10px 2px 6px;margin:3px 0;background:#161f2a;border-color:#2a323c;white-space:nowrap;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-mt:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-all2{color:#c9d2dc !important;font-size:17px;font-weight:700;}',
            '#tv-sm-shelf .tv-shl-ec{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:8px;align-items:start;margin-top:8px;}',
            '#tv-sm-shelf .tv-shl-ecol{display:flex;flex-direction:column;gap:4px;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-eh{display:flex;align-items:center;gap:8px;padding:0 8px;height:76px;overflow:hidden;margin:0;background:#161f2a;border-color:#2a323c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-eh:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-ek{flex:0 0 auto;width:30px;text-align:center;font-size:26px;font-weight:900;line-height:1;color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-ex{min-width:0;display:block;}',
            '#tv-sm-shelf .tv-shl-e1{display:block;font-size:14px;font-weight:800;line-height:1.15;color:#fff;}',
            '#tv-sm-shelf .tv-shl-e2{display:block;font-size:12px;font-weight:600;color:#9aa6b4;margin-top:2px;}',
            '#tv-sm-shelf .tv-shl-ecol .tv-sm-fi:not(.tv-shl-eh){margin:0;padding:6px 12px;font-size:17px;font-weight:700;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-all{display:flex;align-items:center;gap:12px;padding:10px 16px;margin:0;font-size:19px;font-weight:800;color:#F4C242 !important;background:#161f2a;border-color:#2a323c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-all:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-all span{font-size:13px;font-weight:600;color:#9aa6b4;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-fc{display:flex;align-items:center;gap:12px;padding:6px 12px;margin:0 0 4px 0;background:#161f2a;border-color:#2a323c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-fc.tv-fav-on::before{content:none;}',
            '#tv-sm-shelf .tv-shl-fc.tv-fav-on .tv-shl-fc1::before{content:"\\2605  ";color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fcl{flex:0 0 auto;width:80px;height:58px;object-fit:contain;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fcx{min-width:0;display:block;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fcs{flex:0 0 auto;width:0;height:58px;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fcld{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-fc:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fc1{display:block;font-size:17px;font-weight:700;line-height:1.15;color:#fff;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-fc2{display:block;font-size:13px;font-weight:600;color:#c9d2dc;margin-top:3px;}',
            '#tv-sm-shelf .tv-shl-fc .tv-shl-ft3{display:block;margin-top:3px;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-hl{padding:4px 6px 6px 6px;font-size:13px;line-height:15px;font-weight:700;color:#F4C242 !important;white-space:nowrap;}',
            '#tv-sm-shelf .tv-sm-fi.tv-shl-hl:focus{color:#F4C242 !important;}',
            '#tv-sm-shelf .tv-sm-fi.tv-ssb-b{margin:0;padding:7px 14px;font-size:16px;font-weight:700;background:#161f2a;border-color:#2a323c;white-space:nowrap;}',
            '#tv-sm-shelf .tv-sm-fi.tv-ssb-b:focus{background:#172029;border-color:#F4C242;}',
            '#tv-sm-shelf .tv-sm-fi.tv-ssb-logo{display:flex;align-items:center;gap:10px;margin:0 0 0 -10px;padding:4px 10px;}',
            '#tv-sm-shelf .tv-ssb-c .tvsc-host{padding:7px 10px 8px !important;}',
            '#tv-sm-shelf .tv-ssb-c .tvsc .nm{margin-top:4px;padding-bottom:6px;font-size:16px;-webkit-line-clamp:2;}',
            '#tv-sm-shelf .tv-ssb-c .tvsc .ft{margin-top:6px;}',
            '#tv-sm-shelf .tv-cm3{display:grid;grid-template-columns:280px minmax(0,1fr) 220px;gap:24px;align-items:start;}',
            '#tv-sm-shelf .tv-cm3 > .tv-shl-t{grid-column:1 / 3;grid-row:1;margin:0;}',
            '#tv-sm-shelf .tv-cm3 > #tv-cm-top{grid-column:1 / 3;grid-row:2;display:grid;grid-template-columns:280px minmax(0,1fr);column-gap:24px;align-items:start;margin-top:-14px;}',
            '#tv-sm-shelf .tv-cm3 > #tv-cm-top > .tv-cm-h1{grid-column:1;grid-row:1 / 7;}',
            '#tv-sm-shelf .tv-cm3 > #tv-cm-top > a:not(.tv-cm-h1){grid-column:2;}',
            '#tv-sm-shelf .tv-cm3 > div:last-child{grid-column:3;grid-row:1 / 3;}',
            '#tv-sm-shelf .tv-cm3 > div:last-child .tv-sm-fi{padding:4px 10px;}',
            '#tv-sm-shelf .tv-sm-fi{cursor:pointer;display:block;box-sizing:border-box;padding:7px 10px;margin:1px 0;border-radius:8px;border:2px solid transparent;font-size:17px;font-weight:600;color:#c9d2dc !important;text-decoration:none !important;outline:none !important;white-space:normal;}',
            '#tv-sm, #tv-sm *, #tv-sm-shelf, #tv-sm-shelf *{-webkit-tap-highlight-color:transparent !important;}',
            '#tv-sm-shelf .tv-sm-fi:hover, #tv-sm .tv-sm-item:hover, #tv-sm .tv-sm-item:hover *{opacity:1 !important;filter:none !important;mix-blend-mode:normal !important;}',
            '#tv-sm-shelf .tv-sm-fi:focus{background:#172029;border-color:#F4C242;color:#ffffff !important;font-weight:700;box-shadow:none !important;}',
            // Home shelf (2.78.0)
            '#tv-sm-shelf .tv-hs-top{margin:0 0 12px 0;}',
            '#tv-sm-shelf .tv-hs-top .tv-sm-fi{font-size:19px;padding:9px 12px;}',
            '#tv-sm-shelf .tv-hs-cols{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:20px;}',
            '#tv-sm-shelf .tv-hs-h{color:#F4C242;}',
            '#tv-sm-shelf .tv-sm-fi.tv-hs-v{display:flex;align-items:center;gap:12px;padding:6px;margin:0 0 6px 0;}',
            '#tv-sm-shelf .tv-hs-im{flex:0 0 112px;width:112px;height:63px;border-radius:6px;background:#172029 center/cover no-repeat;}',
            '#tv-sm-shelf .tv-hs-tt{min-width:0;font-size:14px;font-weight:600;line-height:1.25;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden;word-break:normal;overflow-wrap:break-word;}',
            '#tv-sm-shelf .tv-sm-fi.tv-hs-all{font-size:14px;padding:5px 8px;color:#9aa6b4 !important;}',
            '#tv-sm-shelf .tv-hs-empty{font-size:14px;color:#9aa6b4;padding:6px 2px 10px 2px;}',
            '#tv-sm-shelf .tv-hs-rowsh{margin-top:18px;}',
            '#tv-sm-shelf .tv-hs-rows{column-count:3;column-gap:8px;}',
            '#tv-sm .tv-sch-pill{font-style:normal;margin-left:10px;background:#F4C242;color:#111;font-size:12px;font-weight:800;letter-spacing:.06em;padding:2px 7px;border-radius:5px;vertical-align:middle;white-space:nowrap;}',
            '#tv-sm-shelf, #tv-sm-shelf *{word-break:normal !important;overflow-wrap:normal !important;word-wrap:normal !important;hyphens:none !important;-webkit-hyphens:none !important;}',
            '#tv-sm-shelf .tv-sch-wrap{display:flex;align-items:stretch;}',
            '#tv-sm-shelf .tv-sch-up{flex:1 1 0;min-width:0;padding-right:18px;}',
            '#tv-sm-shelf .tv-sch-up .tv-shl-t{color:#F4C242;}',
            '#tv-sm-shelf .tv-sch-sep{flex:0 0 1px;background:#2a323c;}',
            '#tv-sm-shelf .tv-sch-past{flex:0 0 50%;box-sizing:border-box;padding-left:20px;}',
            '#tv-sm-shelf .tv-sch-tile{display:flex;gap:14px;padding:10px;border:2px solid #2a323c;border-radius:12px;background:#0f1620;margin:0 0 10px 0;}',
            '#tv-sm-shelf .tv-sch-poster{flex:0 0 28%;width:28%;height:auto;align-self:flex-start;border-radius:8px;object-fit:cover;}',
            '#tv-sm-shelf .tv-sch-info{flex:1 1 0;min-width:0;display:flex;flex-direction:column;gap:5px;}',
            '#tv-sm-shelf .tv-sch-lbl{display:flex;gap:8px;align-items:center;font-size:13px;color:#9aa6b4;}',
            '#tv-sm-shelf .tv-sch-tg, #tv-ev .tv-sch-tg{background:#F4C242;color:#111;font-weight:800;font-size:11px;letter-spacing:1px;padding:3px 7px;border-radius:4px;}',
            '#tv-sm-shelf .tv-sch-ttl{font-size:19px;font-weight:700;line-height:1.2;color:#fff;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2;overflow:hidden;}',
            '#tv-sm-shelf .tv-sch-v{font-size:14px;color:#c9d2dc;}',
            '#tv-sm-shelf .tv-sch-when{font-size:19px;font-weight:800;color:#F4C242;}',
            '#tv-sm-shelf .tv-sch-jst{font-size:12px;color:#9aa6b4;}',
            '#tv-sm-shelf .tv-sch-btns{display:flex;gap:8px;margin-top:4px;}',
            '#tv-sm-shelf .tv-sch-up .tv-sch-tile, #tv-sm-shelf .tv-sch-past .tv-sch-tile{box-sizing:border-box;}',
            '#tv-sm-shelf .tv-sch-past{padding-top:0;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-btn{display:flex;align-items:center;gap:8px;font-size:15px;padding:7px 12px;margin:0;border:2px solid #2a323c;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-btn.tv-sch-watch{background:#D62839;border-color:#D62839;color:#fff !important;font-weight:800;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-btn.tv-sch-watch:focus{background:#E8374A !important;border-color:#F4C242 !important;color:#fff !important;}',
            '#tv-sm-shelf .tv-sch-then{font-size:11px;letter-spacing:1px;font-weight:700;color:#9aa6b4;margin:8px 4px 6px 4px;}',
            '#tv-sm-shelf .tv-sch-row{display:flex;gap:6px;align-items:stretch;margin:0 0 6px 0;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-main{flex:1 1 0;min-width:0;display:flex;flex-direction:column;gap:1px;margin:0;padding:7px 12px;background:#161f2a;}',
            '#tv-sm-shelf .tv-sch-d{font-size:12px;font-weight:800;color:#F4C242;}',
            '#tv-sm-shelf .tv-sch-t{font-size:15px;font-weight:700;line-height:1.2;}',
            '#tv-sm-shelf .tv-sch-s{font-size:11px;font-weight:600;color:#9aa6b4;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-bellb{flex:0 0 auto;display:flex;align-items:center;margin:0;padding:0 12px;background:#161f2a;}',
            '#tv-sm-shelf .tv-sm-fi.tv-sch-btn:focus, #tv-sm-shelf .tv-sm-fi.tv-sch-main:focus, #tv-sm-shelf .tv-sm-fi.tv-sch-bellb:focus{border-color:#F4C242 !important;background:#172029 !important;color:#ffffff !important;}',
            '#tv-sm-shelf .tv-sch-pastcols{column-count:2;column-gap:6px;}',
            '#tv-sm-shelf .tv-sch-pastcols .tv-sm-fi{font-size:16px;word-break:normal;overflow-wrap:normal;hyphens:none;-webkit-hyphens:none;}',
            '#tv-ev{position:fixed;left:0;top:0;right:0;bottom:0;z-index:2147483000;background:#0b1118;color:#fff;font-family:Arial,Helvetica,sans-serif;}',
            '#tv-ev .tv-ev-in{display:flex;height:100%;}',
            '#tv-ev .tv-ev-pc{flex:0 0 auto;height:100%;background:#0B1118;display:flex;align-items:center;}',
            '#tv-ev .tv-ev-pc img{height:100%;width:auto;display:block;}',
            '#tv-ev, #tv-ev *{word-break:normal !important;overflow-wrap:normal !important;word-wrap:normal !important;hyphens:none !important;-webkit-hyphens:none !important;}',
            '#tv-ev .tv-ev-top{font-size:15px;font-weight:800;letter-spacing:.14em;color:#F4C242;}',
            'html.tv-ev-open #tv-sm-tab{z-index:2147483001;}',
            'html.tv-ev-open #tv-sm-scrim{z-index:2147483001;}',
            'html.tv-ev-open #tv-sm{z-index:2147483002;}',
            'html.tv-ev-open #tv-sm-shelf{z-index:2147483003;}',
            '#tv-ev .tv-ev-tx{flex:1 1 0;min-width:0;padding:4vh 3vw;display:flex;flex-direction:column;gap:12px;overflow:hidden;}',
            '#tv-ev .tv-ev-lbl{display:flex;gap:10px;align-items:center;font-size:14px;color:#9aa6b4;}',
            '#tv-ev .tv-ev-h{font-size:30px;font-weight:700;line-height:1.15;}',
            '#tv-ev .tv-ev-cols{display:flex;gap:40px;flex-wrap:wrap;}',
            '#tv-ev .tv-ev-k{font-size:12px;font-weight:700;letter-spacing:1.2px;color:#9aa6b4;}',
            '#tv-ev .tv-ev-big{font-size:28px;font-weight:800;color:#F4C242;}',
            '#tv-ev .tv-ev-mid{font-size:20px;font-weight:700;}',
            '#tv-ev .tv-ev-s{font-size:14px;color:#c9d2dc;}',
            '#tv-ev .tv-ev-bs{display:flex;gap:10px;flex-wrap:wrap;}',
            '#tv-ev .tv-ev-b{cursor:pointer;padding:11px 18px;border-radius:8px;border:2px solid #2a323c;font-size:16px;font-weight:600;color:#fff;outline:none;}',
            '#tv-ev .tv-ev-b.tv-ev-on{background:#F4C242;color:#111;border-color:#F4C242;font-weight:800;}',
            '#tv-ev .tv-ev-b:focus{border-color:#F4C242 !important;box-shadow:none !important;outline:none !important;}',
            '#tv-ev .tv-ev-b{box-shadow:none !important;outline:none !important;}',
            '#tv-ev .tv-ev-st{font-size:14px;color:#F4C242;min-height:20px;}',
            '#tv-ev .tv-ppv-qr{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:5vw;padding:5vh 5vw;background:#0b1118;}',
            '#tv-ev .tv-ppv-qrbox{background:#fff;padding:14px;border-radius:12px;width:34vh;height:34vh;flex:0 0 auto;}',
            '#tv-ev .tv-ppv-qrbox svg{width:100%;height:100%;display:block;}',
            '#tv-ev .tv-ppv-qrtx{display:flex;flex-direction:column;gap:12px;max-width:48vw;}',
            '#tv-ev .tv-ppv-qrs{font-size:18px;color:#c9d2dc;}',
            '#tv-ev .tv-ppv-qru{font-size:13px;color:#9aa6b4;word-break:break-all;}',
            '#tv-ev .tv-ppv-steps{display:grid;grid-template-columns:repeat(4,1fr);gap:10px;margin-top:6px;}',
            '#tv-ev .tv-ppv-step{background:#141a22;border:1px solid #2a323c;border-radius:10px;padding:10px 12px;display:flex;flex-direction:column;gap:6px;min-width:0;}',
            '#tv-ev .tv-ppv-h{display:flex;align-items:center;gap:8px;min-width:0;}',
            '#tv-ev .tv-ppv-n{flex:0 0 auto;width:24px;height:24px;border-radius:50%;background:#7B5CFF;color:#fff;font-size:13px;font-weight:800;display:flex;align-items:center;justify-content:center;}',
            '#tv-ev .tv-ppv-n.tv-ppv-done{background:#2e9e5b;}',
            '#tv-ev .tv-ppv-t{font-size:15px;font-weight:700;}',
            '#tv-ev .tv-ppv-s{font-size:12px;color:#9aa6b4;line-height:1.3;}',
            '#tv-ev .tv-ppv-bt{display:flex;flex-direction:column;gap:6px;margin-top:auto;}',
            '#tv-ev .tv-ppv-b{padding:8px 10px;font-size:14px;text-align:center;}',
            '#tv-ev .tv-ppv-b.tv-ppv-on{border-color:#2e9e5b;}',
            '#tv-ev .tv-ev-mc{display:grid;grid-template-columns:1fr 1fr;gap:5px;margin-top:16px;}',
            '#tv-ev .tv-ev-m{background:#121922;border:2px solid #222b36;border-radius:10px;padding:5px 12px;}',
            '#tv-ev .tv-ev-mt{font-size:12px;font-weight:700;letter-spacing:1px;color:#F4C242;}',
            '#tv-ev .tv-ev-ms{font-size:15px;font-weight:600;line-height:1.3;}',
            '#tv-ev .tv-ev-vs{color:#9aa6b4;font-weight:400;}',
            '#tv-ev .tv-ev-hint{margin-top:auto;font-size:13px;color:#9aa6b4;}',
            '#tv-rem-toast{position:fixed;right:28px;top:24px;z-index:2147483001;width:420px;max-width:80vw;box-sizing:border-box;display:flex;gap:14px;padding:14px 16px;border-radius:12px;background:#121922;border:2px solid #2a323c;border-left:6px solid #F4C242;color:#fff;font-family:Arial,Helvetica,sans-serif;cursor:pointer;}',
            '#tv-rem-toast img{width:58px;height:82px;object-fit:cover;border-radius:6px;flex:0 0 auto;}',
            '#tv-rem-toast .tv-rt-h{font-size:11px;font-weight:800;letter-spacing:1.2px;color:#F4C242;}',
            '#tv-rem-toast .tv-rt-t{font-size:18px;font-weight:700;line-height:1.2;margin:3px 0;}',
            '#tv-rem-toast .tv-rt-s{font-size:13px;color:#c9d2dc;}',
            '#tv-sm-toast{position:absolute;left:24px;right:24px;bottom:86px;padding:9px 12px;border-radius:10px;background:#172029;border:2px solid #2a323c;color:#F4C242;font-size:15px;font-weight:700;text-align:center;pointer-events:none;transition:opacity .3s;}',
            '#tv-sm .tv-sm-homegrp.tv-sm-expanded > .tv-sm-home svg:first-child{stroke:#F4C242;}',
            '#tv-sm .tv-sm-acctgrp{border-top:1px solid #222b36;margin-top:4px;padding-top:4px;}',
            '#tv-sm .tv-sm-acct{color:#F4C242 !important;}',
            '#tv-sm .tv-sm-acl{display:flex;align-items:center;gap:12px;}',
            '#tv-sm .tv-sm-acct .tv-sm-person{flex:0 0 auto;}',
            '#tv-sm .tv-sm-foot{position:relative;border-top:1px solid #222b36;padding-top:10px;display:flex;align-items:center;gap:10px;}',
            '#tv-sm .tv-sm-ver{position:absolute;left:0;right:0;bottom:-19px;height:14px;line-height:14px;text-align:center;font-size:12px;color:#7d8794;pointer-events:none;}',
            '#tv-sm .tv-sm-lang{flex:1 1 auto;display:flex !important;width:100%;padding:0;gap:0;min-height:40px;border:3px solid #2a323c !important;border-radius:22px;overflow:hidden;justify-content:stretch;}',
            '#tv-sm .tv-sm-lang:focus{border-color:#F4C242 !important;}',
            '#tv-sm .tv-sm-lang span{flex:1 1 50%;text-align:center;padding:7px 16px;font-size:17px;font-weight:700;color:#c9d2dc;}',
            '#tv-sm .tv-sm-lang span.tv-sm-on{background:#F4C242;color:#0B1118;}',
            '#tv-sm-tab{position:fixed;left:0;top:42%;width:26px;height:110px;border-radius:0 12px 12px 0;background:rgba(17,23,30,.92);border:1px solid #2a323c;border-left:0;z-index:99990;display:flex;align-items:center;justify-content:center;pointer-events:none;}',
            'html.tv-sm-open #tv-sm-tab{display:none;}',
            '#tv-sm-hint{position:fixed;left:40px;top:calc(42% + 26px);height:58px;padding:0 22px;border-radius:29px;background:#F4C242;color:#0B1118;z-index:99991;display:flex;align-items:center;gap:10px;font:700 20px Arial,Helvetica,sans-serif;pointer-events:none;transition:opacity .6s;}',
            'html.tv-sm-open #tv-sm-hint{display:none;}',
            '#tv-page-title{display:flex;align-items:center;gap:18px;box-sizing:border-box;padding:22px 40px 12px 40px;font:400 36px Arial,Helvetica,sans-serif;color:#ffffff;background:#0B1118;}',
            '#tv-page-title .tv-pt-bar{flex:0 0 auto;width:12px;height:44px;background:#F4C242;}',
            '#tv-page-title .tv-pt-txt{min-width:0;line-height:1.2;}'
          ].join('\n');
          (document.head || document.documentElement).appendChild(st);
          if (window.__tvSub) window.__tvSub('mCss');

          var isOpen = false;
          var prevFocus = null;
          var panel = null, scrim = null;

          function setNativeFlag(v) {
            try { if (window.AndroidHost && window.AndroidHost.setSideMenuOpen) window.AndroidHost.setSideMenuOpen(!!v); } catch (e) {}
          }

          function chev() {
            return '<svg class="tv-sm-chev" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 6l6 6-6 6"/></svg>';
          }
          // Menu style: "shelf" (long sections open a panel to the right of the menu) or "classic" (everything inline).
          // Left on a top-level menu row switches between them; the choice is remembered.
          var MODE_KEY = 'tvMenuModeV1';
          function shelfMode() { return true; }
          function metricsLabel(st) { return T('Anonymous usage stats: ', '匿名の利用統計: ') + (st === 'on' ? T('On', 'オン') : T('Off', 'オフ')); }
          function group(label, rows, shelfKey) {
            if (shelfKey && shelfMode()) {
              return '<div class="tv-sm-grp notranslate" translate="no"><div class="tv-sm-item" tabindex="0" role="button" data-shelf="' + shelfKey + '"><span>' + esc(label) + '</span>' + chev() + '</div></div>';
            }
            var h = '<div class="tv-sm-grp notranslate" translate="no"><div class="tv-sm-item" tabindex="0" role="button" data-grp="1"><span>' + esc(label) + '</span>' + chev() + '</div><div class="tv-sm-subs">';
            rows.forEach(function(r) {
              h += '<a class="tv-sm-item tv-sm-sub" tabindex="0" data-go="' + esc(r[1]) + '" href="' + esc(absUrl(r[1])) + '">' + esc(isJa() && r[2] ? r[2] : r[0]) + '</a>';
            });
            return h + '</div></div>';
          }
          // App page shell (2.71.0): a shell page has no site header, so the menu shows the account as it was on the
          // last real site page (remembered in tvAcctV1 each time the menu is built there).
          var SHELL = !!window.__tvShell, ACCT_KEY = 'tvAcctV1';
          function acctSaved() { try { return JSON.parse(lsGet(ACCT_KEY) || 'null') || {}; } catch (e) { return {}; } }
          function acctRemember(name, links) {
            if (SHELL) return;
            try {
              lsSet(ACCT_KEY, JSON.stringify({ t: Date.now(), on: 1, name: name, links: links.map(function(l) {
                var h = l.el.getAttribute('href') || '';
                var plain = !!h && h.charAt(0) !== '#' && !/^javascript:/i.test(h) && !l.el.getAttribute('data-method') && !l.el.getAttribute('onclick');
                return { label: l.label, href: plain ? l.el.href : '' };
              }) }));
            } catch (e) {}
          }
          function acctForget() { if (!SHELL && document.readyState === 'complete') lsSet(ACCT_KEY, JSON.stringify({ t: Date.now(), on: 0 })); }
          function signedIn() { return SHELL ? !!acctSaved().on : !!document.querySelector('.box-dropdown-key'); }
          // The account name and menu come from the site's header, which is hidden, so the page's translator
          // never reaches it. They are drawn in the menu where the translator can, and what it produces is
          // remembered so the next opening shows the English straight away.
          var XLAT_KEY = 'tvAcctXlatV1';
          function readXlat() { try { return JSON.parse(lsGet(XLAT_KEY) || '{}') || {}; } catch (e) { return {}; } }
          function hasJa(t) { return /[\u3040-\u30ff\u3400-\u9fff]/.test(t || ''); }
          function xl(t) {
            if (isJa() || !hasJa(t)) return t;
            var m = readXlat();
            return m[t] || t;
          }
          function learnXlat() {
            if (isJa()) return;
            var n = 0;
            var tm = setInterval(function() {
              n++;
              if (!isOpen || !panel || n > 20) { clearInterval(tm); return; }
              var m = readXlat(), changed = false;
              Array.prototype.forEach.call(panel.querySelectorAll('[data-orig]'), function(el) {
                var orig = el.getAttribute('data-orig');
                var cur = (el.textContent || '').replace(/\s+/g, ' ').trim();
                if (orig && hasJa(orig) && cur && !hasJa(cur) && m[orig] !== cur) { m[orig] = cur; changed = true; }
              });
              if (changed) lsSet(XLAT_KEY, JSON.stringify(m));
            }, 400);
          }
          function acctName() {
            if (SHELL) return acctSaved().name || T('Account', 'アカウント');
            var k = document.querySelector('.box-dropdown-key');
            var t = k ? (k.textContent || '').replace(/\s+/g, ' ').trim() : '';
            return t || T('Account', 'アカウント');
          }
          // The account menu's own links (My page, Log out, ...): read from the header the site draws, which is
          // hidden but still there, and pressed through the real link so nothing about them changes.
          function acctLinks() {
            if (SHELL) return (acctSaved().links || []).map(function(l) { return { label: l.label, href: l.href || '' }; });
            var menu = document.querySelector('.tv-acct-menu, [data-tv-acct] .dropdown-container');
            if (!menu) return [];
            var out = [];
            Array.prototype.forEach.call(menu.querySelectorAll('a'), function(a) {
              var t = (a.textContent || '').replace(/\s+/g, ' ').trim();
              if (t) out.push({ label: t, el: a });
            });
            return out;
          }
          function logoSrc() {
            var img = document.querySelector('h1 a img, .nav-inner h1 img, header a img, .logo img');
            return img && img.src ? img.src : '';
          }

          function build() {
            var years = [ERA_TEST].concat(yearsList());
            var ja = isJa();
            var logo = logoSrc();
            var h = '';
            // 3.2.4: Ask StarScope (your build) is an icon button on the search row, after the box: Up from the menu lands on
            // it (not on the box, which opens the keyboard); Left goes to the box, and Right from an empty box comes back.
            var askOk = false; try { askOk = !!(window.AndroidHost && AndroidHost.askOn && AndroidHost.askOn()); } catch (e) {}
            if (askOk) h += '<div class="tv-sm-toprow">';
            h += '<div class="tv-sm-item tv-sm-search notranslate" translate="no" data-search="1"><svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="#9aa6b4" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/></svg><span class="tv-sm-formhost"></span><span class="tv-sm-mic" aria-hidden="true"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="#4DA3FF" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3M9 21h6"/></svg></span></div>';
            if (askOk) h += '<a class="tv-sm-item tv-sm-ask notranslate" translate="no" tabindex="0" data-go="/mypage?tvask=1" href="' + BASE + '/mypage?tvask=1" aria-label="' + esc(T('Ask StarScope', 'StarScopeに質問')) + '"><svg width="36" height="36" viewBox="0 -16 64 64" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="#ffffff"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="#ffffff"/><path d="M33 12.5H40V27.5H33Z" fill="#ffffff"/><ellipse cx="40" cy="20" rx="4.5" ry="8.5" fill="#0B1118" stroke="#ffffff" stroke-width="1.4"/></g><path d="M23 25L14 45M25 25L34 45M24 25V44" stroke="#ffffff" stroke-width="2.4" stroke-linecap="round" fill="none"/><path fill="#F4C242" d="M52 -14Q52 -4 62 -4Q52 -4 52 6Q52 -4 42 -4Q52 -4 52 -14Z"/><path fill="#F4C242" d="M40 -12Q40 -7.5 44.5 -7.5Q40 -7.5 40 -3Q40 -7.5 35.5 -7.5Q40 -7.5 40 -12Z"/><path fill="#F4C242" d="M58 8Q58 11 61 11Q58 11 58 14Q58 11 55 11Q58 11 58 8Z"/></svg></a></div>';
            h += '<div class="tv-sm-list"><div class="tv-sm-logorow"><div class="tv-sm-grp tv-sm-homegrp notranslate" translate="no"><a class="tv-sm-item tv-sm-home notranslate" translate="no" tabindex="0" ' + (shelfMode() ? 'data-shelf="home"' : 'data-go="/" data-homegrp="1"') + ' href="' + BASE + '/" aria-label="Home"><svg width="30" height="30" viewBox="0 0 24 24" fill="none" stroke="#ffffff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 11l9-8 9 8"/><path d="M5 10v10h5v-6h4v6h5V10"/></svg>' + (logo ? '<img src="' + esc(logo) + '" alt="">' : '') + chev() + '</a><div class="tv-sm-subs">' + (shelfMode() ? [] : homeList()).map(function(r) { return '<a class="tv-sm-item tv-sm-sub" tabindex="0" data-go="' + esc(r[1]) + '" href="' + esc(absUrl(r[1])) + '">' + esc(isJa() && r[2] ? r[2] : r[0]) + '</a>'; }).join('') + '</div></div></div>';
            // A to Z by English name; the account (or Log in) is last, set apart by a divider.
            h += group(T('Championships', '王座'), CHAMPS, 'champs');
            var facRows = factionRows();
            if (facRows.length) h += group(T('Factions', 'ユニット'), facRows, 'factions');
            h += group(T('Tag Teams', 'タッグチーム'), [['All Tag Teams', '/mypage?tvteams=1', 'すべてのタッグチーム'], ['Tag League', '/mypage?tvteams=1&league=0', 'タッグリーグ']], 'tagteams');
            if (matchTypeGroups().length) h += group(T('Matches', '試合'), matchTypeRows(), 'matchtypes');
            var showsRow = group(T('Shows', '番組'), showsList(), 'shows');
            var showsPill = schedPillHtml();
            if (showsPill) showsRow = showsRow.replace('<span>' + esc(T('Shows', '番組')) + '</span>', '<span>' + esc(T('Shows', '番組')) + showsPill + '</span>');
            h += showsRow;
            h += group(T('Wrestlers', '選手'), currentWrestlers(), 'current');
            h += group(T('Years', '年別'), years, 'years');
            var PERSON = '<svg class="tv-sm-person" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#F4C242" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="8" r="4"/><path d="M4 21c0-4.4 3.6-7 8-7s8 2.6 8 7"/></svg>';
            if (signedIn()) {
              var links = acctLinks();
              window.__tvMenuAcct = links;
              var an = acctName();
              acctRemember(an, links);
              // StarScope, My Favorites, then the account; the divider sits above the first of them. (2.83.0: StarScope
              // takes Community's place; Community's two charts are links in the Matches flyout.)
              // 2.131.0: the StarScope entry is off (logging and corrections now go through the phone companion app). Its
              // flyout, page and card check are all still in the app: SCOPE_NAV = true brings the entry back as it was.
              var SCOPE_NAV = false;
              var scopeGrp = SCOPE_NAV && window.__tvScope ? group('StarScope', [[T('Recently added', '新着'), '/mypage?tvscope=recent', '新着']], 'starscope') : '';
              if (scopeGrp) h += scopeGrp.replace('class="tv-sm-grp', 'class="tv-sm-grp tv-sm-acctgrp');
              var favGrp = group(T('My Favorites', 'お気に入り'), FAVS, 'favs');
              h += scopeGrp ? favGrp : favGrp.replace('class="tv-sm-grp', 'class="tv-sm-grp tv-sm-acctgrp');
              h += '<div class="tv-sm-grp"><div class="tv-sm-item tv-sm-acct" tabindex="0" role="button" ' + (shelfMode() ? 'data-shelf="acct"' : 'data-grp="1"') + '><span class="tv-sm-acl">' + PERSON + '<span data-orig="' + esc(an) + '">' + esc(xl(an)) + '</span></span>' + chev() + '</div><div class="tv-sm-subs"></div></div>';
            } else {
              acctForget();
              h += '<div class="tv-sm-grp tv-sm-acctgrp"><a class="tv-sm-item tv-sm-acct" tabindex="0" data-go="/login" href="' + BASE + '/login"><span class="tv-sm-acl">' + PERSON + '<span>' + esc(T('Log in', 'ログイン')) + '</span></span></a></div>';
            }
            h += '</div>';
            h += '<div class="tv-sm-foot notranslate" translate="no"><div class="tv-sm-item tv-sm-lang" tabindex="0" role="button" data-lang="1" aria-label="Language"><span class="' + (ja ? '' : 'tv-sm-on') + '">EN</span><span class="' + (ja ? 'tv-sm-on' : '') + '">\u65e5\u672c\u8a9e</span></div>' + appVerHtml();
            h += '</div>';
            panel.innerHTML = h;
          }

          function appVerHtml() {
            var v = '';
            try { v = window.AndroidHost && AndroidHost.appVersion ? AndroidHost.appVersion() : ''; } catch (e) {}
            return v ? '<div class="tv-sm-ver">v' + esc(v) + '</div>' : '';
          }

          function ensureDom() {
            if (panel && panel.isConnected) return;
            var host = document.body || document.documentElement;
            scrim = document.createElement('div');
            scrim.id = 'tv-sm-scrim';
            panel = document.createElement('div');
            panel.id = 'tv-sm';
            host.appendChild(scrim);
            host.appendChild(panel);
          }

          // The search box is the site's own (the one the old header used, which opens the keyboard properly):
          // it is moved into the menu while the menu is open and put back in the header when it closes.
          var searchOrigin = null;
          function realSearchForm() {
            var f = document.querySelector('#tv-header-flex-wrapper form') || document.querySelector('form.form-inline');
            return (f && !(panel && panel.contains(f))) ? f : null;
          }
          function mountSearch() {
            var host = panel.querySelector('.tv-sm-formhost');
            if (!host) return;
            var f = realSearchForm();
            if (f && f.parentNode) {
              searchOrigin = { parent: f.parentNode, next: f.nextSibling, form: f };
              host.appendChild(f);
            } else {
              // 3.0.1: app-drawn pages have no site form to borrow, so the box gets its own form. Enter or the
              // keyboard's Go key submits it, and submitSearch() opens the site's search for what was typed.
              host.innerHTML = '<form id="tv-sm-qf" action="/contents/search" method="get"><input id="tv-sm-q" name="q[keyword]" type="text" enterkeyhint="search" autocomplete="off" placeholder="' + esc(T('Search videos or wrestlers', '動画・選手を検索')) + '"></form>';
              var qf = host.querySelector('#tv-sm-qf');
              if (qf) qf.addEventListener('submit', function(e) { e.preventDefault(); submitSearch(); });
            }
          }
          function unmountSearch() {
            if (searchOrigin && searchOrigin.parent) {
              try { searchOrigin.parent.insertBefore(searchOrigin.form, (searchOrigin.next && searchOrigin.next.parentNode === searchOrigin.parent) ? searchOrigin.next : null); } catch (e) {}
            }
            searchOrigin = null;
          }
          function searchInput() {
            return panel ? panel.querySelector('.tv-sm-formhost input[type="text"], .tv-sm-formhost input.form-control, .tv-sm-formhost input[name="q[keyword]"], .tv-sm-formhost input:not([type="submit"]):not([type="hidden"])') : null;
          }

          function items() {
            if (!panel) return [];
            return Array.prototype.filter.call(panel.querySelectorAll('.tv-sm-item'), function(el) {
              return el.offsetParent !== null || el.getClientRects().length > 0;
            });
          }
          function focusItem(el) {
            if (!el) return;
            if (el.classList && el.classList.contains('tv-sm-search')) { var si = searchInput(); if (si) el = si; }
            try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
            try { el.scrollIntoView({ block: 'nearest' }); } catch (e) {}
          }
          function move(d) {
            var list = items();
            var cur = document.activeElement;
            var curRow = cur && cur.closest ? cur.closest('.tv-sm-item') : null;
            var i = list.indexOf(curRow || cur);
            if (i < 0) i = 0; else i = Math.max(0, Math.min(list.length - 1, i + d));
            focusItem(list[i]);
          }
          function collapseAll(except) {
            Array.prototype.forEach.call(panel.querySelectorAll('.tv-sm-grp.tv-sm-expanded'), function(g) {
              if (g !== except) g.classList.remove('tv-sm-expanded');
            });
          }

          function openMenu() {
            if (isOpen) return;
            ensureDom();
            // never stay hidden by a page sweep (the search box lives in here while the menu is open)
            if (panel.dataset.tvHidden) { delete panel.dataset.tvHidden; }
            panel.style.removeProperty('display');
            homeRows();
            build();
            mountSearch();
            prevFocus = document.activeElement;
            isOpen = true;
            document.documentElement.classList.add('tv-sm-open');
            lsSet(HINT_KEY, '99');
            var hint = document.getElementById('tv-sm-hint');
            if (hint && hint.parentNode) hint.parentNode.removeChild(hint);
            setNativeFlag(true);
            learnXlat();
            setTimeout(function() { var L0 = items(), sk = panel.querySelector('.tv-sm-ask') ? 1 : 0; focusItem(L0[2 + sk] || L0[0]); }, 30);   // 3.2.4: the same first entry with the Ask icon in the list
          }
          function closeMenu() {
            if (!isOpen) return false;
            try { localStorage.removeItem(REOPEN_KEY); } catch (e) {}
            closeShelf(false);
            isOpen = false;
            unmountSearch();
            document.documentElement.classList.remove('tv-sm-open');
            setNativeFlag(!!evEl);   // an open event page still wants Back
            try { if (document.activeElement && panel && panel.contains(document.activeElement)) document.activeElement.blur(); } catch (e) {}
            var back = prevFocus;
            if (back && back.isConnected) {
              try { back.focus({ preventScroll: true }); } catch (e) { try { back.focus(); } catch (e2) {} }
            }
            return true;
          }
          window.__tvMenuClose = function() { if (shelfEl) { closeShelf(true); return true; } if (isOpen) { closeMenu(); return true; } if (evEl) { if (!ppvQrClose()) evClose(); return true; } return closeMenu(); };
          window.__tvOpenMenu = openMenu;
          window.__tvEvOpen = function(id) { evOpen(id); };
          // After a language switch: bring the menu straight back (focus on the language switch) while the page loads behind it.
          (function() {
            var t0 = parseInt(lsGet(REOPEN_KEY) || '0', 10) || 0;
            if (!t0) return;
            // The flag stays until the person closes the menu or 12 seconds pass, so a page that reloads itself
            // a second time while translating still gets the menu back.
            if (Date.now() - t0 > 12000) { try { localStorage.removeItem(REOPEN_KEY); } catch (e) {} return; }
            var tries = 0, done = false;
            function focusLang() {
              var l = panel && panel.querySelector('.tv-sm-lang');
              if (l && isOpen && !(panel.contains(document.activeElement) && document.activeElement === l)) focusItem(l);
            }
            var iv = setInterval(function() {
              tries++;
              if (!lsGet(REOPEN_KEY)) { clearInterval(iv); return; }   // the person closed the menu
              if (document.body && (!done || !panel || !panel.isConnected || !document.documentElement.classList.contains('tv-sm-open'))) {
                // opened, or opened again if the page rebuilt itself and swept the menu away
                done = true; isOpen = false; openMenu(); setTimeout(focusLang, 80);
              }
              if (isOpen && (tries === 15 || tries === 40 || tries === 70)) focusLang();
              if (tries > 80) { clearInterval(iv); try { localStorage.removeItem(REOPEN_KEY); } catch (e) {} }
            }, 100);
          })();

          function go(rel) {
            closeMenu();
            window.location.href = /^https?:/.test(rel) ? rel : (BASE + rel);
          }

          var searchSent = 0;
          function submitSearch() {
            var q = searchInput();
            var v = q ? q.value.trim() : '';
            if (!v) return false;
            if (Date.now() - searchSent < 1500) return true;   // Enter and the form's submit can both arrive
            searchSent = Date.now();
            closeMenu();
            window.location.href = BASE + '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(v);
            return true;
          }

          // ---- shelf flyout (to the right of the menu)
          var shelfEl = null, shelfRow = null;
          // Wrestlers menu (2.64.0): Current | Past | Guests. In private builds the sheet's talent tab is the source of
          // truth for who is where; its list is kept on the TV and checked again (at most once a minute) each time the
          // menu opens, and the open menu redraws when a newer list arrives. Without it the menu is Current | Past as before.
          var ROSTER_KEY = 'tvRosterV1', rosterAsk = 0;
          function rosterSaved() { try { var r = JSON.parse(localStorage.getItem(ROSTER_KEY) || 'null'); return r && r.talent && r.talent.length ? r : null; } catch (e) { return null; } }
          function rosterCheck() {
            try { if (!(AndroidHost.scopeOn && AndroidHost.scopeOn() && AndroidHost.starRoster)) return; } catch (e) { return; }
            if (Date.now() - rosterAsk < 60000) return;
            rosterAsk = Date.now();
            try { AndroidHost.starRoster('r1', JSON.stringify({ action: 'vi_roster' })); } catch (e) {}
          }
          if (window.__tvSub) window.__tvSub('mBuild');
          window.__tvRosterReply = function(id, text) {
            var r; try { r = JSON.parse(text); } catch (e) { return; }
            if (!r || !r.ok || !r.talent || !r.talent.length) return;
            var old = null; try { old = localStorage.getItem(ROSTER_KEY); } catch (e) {}
            var now = JSON.stringify({ t: Date.now(), talent: r.talent, merged: r.merged || [] });
            try { localStorage.setItem(ROSTER_KEY, now); } catch (e) {}
            try { if (old && JSON.stringify(JSON.parse(old).talent) === JSON.stringify(r.talent) && JSON.stringify(JSON.parse(old).merged || []) === JSON.stringify(r.merged || [])) return; } catch (e) {}   // nothing changed: leave the open menu alone
            if (shelfEl && shelfRow && shelfRow.getAttribute('data-shelf') === 'current') {
              var on = shelfEl.querySelector('.tv-shl-wtab.tv-wtab-on'), ae = document.activeElement;
              var tab = on ? on.getAttribute('data-wtab') : '0', fg = ae && shelfEl.contains(ae) ? (ae.getAttribute('data-go') || 'wtab:' + ae.getAttribute('data-wtab')) : '';
              openShelf('current', shelfRow);
              var t2 = shelfEl && shelfEl.querySelector('.tv-shl-wtab[data-wtab="' + tab + '"]');
              if (t2) { t2.dispatchEvent(new Event('focus')); }
              var back = null;
              if (fg) Array.prototype.forEach.call(shelfEl.querySelectorAll('.tv-sm-fi'), function(a) { if ((a.getAttribute('data-go') || 'wtab:' + a.getAttribute('data-wtab')) === fg && a.offsetParent !== null) back = a; });
              if (back || t2) focusItem(back || t2);
            }
          };
          var TELE_SM = '<svg width="14" height="14" viewBox="0 -13 60 60" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="currentColor"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="currentColor"/><path d="M33 12.5H40V27.5H33Z" fill="currentColor"/></g><path d="M23 25L14 45M25 25L34 45M24 25V44" stroke="currentColor" stroke-width="3" stroke-linecap="round" fill="none"/></svg>';
          var WR_ICONS = [
            '<path d="M12 2.5l2.9 6 6.6.9-4.8 4.6 1.2 6.5L12 17.4l-5.9 3.1 1.2-6.5L2.5 9.4l6.6-.9z" fill="currentColor"/>',
            '<path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/><path d="M3.2 3.8v4.6h4.6" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/><path d="M12 7.6V12l3 2" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/>',
            '<path d="M9 2.5h6v4H9z" fill="none" stroke="currentColor" stroke-width="2"/><rect x="4" y="6" width="16" height="15.5" rx="2.5" fill="none" stroke="currentColor" stroke-width="2.2"/><circle cx="12" cy="11.6" r="2.4" fill="currentColor"/><path d="M7.8 18.2c.7-2.2 2.3-3.2 4.2-3.2s3.5 1 4.2 3.2" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"/>'
          ];
          // The three lists as [shown name, path, Japanese name, StarScope matches]. The sheet moves a name between
          // lists and adds names the app's files don't have; the app's own lists stay the base (and the only source
          // when there is no sheet list).
          function wrLists() {
            var cur = currentWrestlers().map(function(r) { return [r[0], r[1], r[2], 0]; });
            var past = pastWrestlers().map(function(r) { return [r[0], r[1], r[2], 0]; });
            var ros = rosterSaved();
            if (!ros) return { cur: cur, past: past, guest: null };
            var tal = ros.talent, low = function(x) { return String(x || '').trim().toLowerCase(); }, by = {}, gone = {};
            (ros.merged || []).forEach(function(m) { if (m[0]) gone[low(m[0])] = 1; if (m[1]) gone[low(m[1])] = 1; });
            tal.forEach(function(t) { by[low(t.en)] = t; if (t.s) by[low(t.s)] = by[low(t.s)] || t; });
            var st = function(r) { return by[low(r[0])] || by[low(SEARCH_AS[r[0]])] || null; };
            var lists = { current: [], past: [], guest: [] }, have = {};
            cur.concat(past).forEach(function(r, i) {
              var t = st(r), k = t ? t.st : (i < cur.length ? 'current' : 'past');
              if (!t && gone[low(r[0])]) return;   // another name for someone already listed
              if (!lists[k]) k = i < cur.length ? 'current' : 'past';
              if (t) { r[3] = +t.n || 0; have[t.id] = 1; }
              if (!have['n:' + low(r[0])]) { have['n:' + low(r[0])] = 1; lists[k].push(r); }
            });
            tal.forEach(function(t) {
              if (have[t.id] || have['n:' + low(t.en)] || !lists[t.st]) return;
              have[t.id] = 1;
              lists[t.st].push([t.en, wrPath(t.s || t.en), t.ja || t.en, +t.n || 0]);
            });
            var az = function(a, b) { return a[0].localeCompare(b[0], 'en', { sensitivity: 'base' }); };
            return { cur: lists.current.sort(az), past: lists.past.sort(az), guest: lists.guest.sort(az) };
          }
          // 2.118.0: a gold telescope after a current wrestler whose whole career is in StarScope (debut on or after the
          // first day of the complete years, assets/starcards.js); Past and Guests no longer show a telescope or count.
          function wrComplete() {
            var S = window.__tvScopeIdx, from = '';
            try { from = S && S.from ? S.from() : ''; } catch (e) { from = ''; }
            if (!from) return null;
            var deb = {}, low = function(x) { return String(x || '').trim().toLowerCase(); };
            try { var D = (JSON.parse(AndroidHost.matchTypesJson()) || {}).debuts || {}; Object.keys(D).forEach(function(k) { if (k.charAt(0) !== '_') deb[low(k)] = String(D[k] || ''); }); } catch (e) {}
            return function(r) { var d = deb[low(r[0])] || deb[low(SEARCH_AS[r[0]])] || ''; return !!d && d >= from; };
          }
          function wrRowsHtml(rows, mark) {
            var cc = null;   // 2.126.0: no telescope in the Wrestlers lists (every career is in the index)
            return rows.map(function(r) {
              var c = cc && cc(r) ? '<span class="tv-wr-c tv-wr-cc" aria-label="StarScope">' + TELE_SM + '</span>' : '';
              return '<a class="tv-sm-fi' + (c ? ' tv-wr-n' : '') + '" tabindex="0" data-go="' + esc(r[1]) + '" href="' + esc(absUrl(r[1])) + '">' + (c ? '<span class="tv-wr-l">' : '') + esc(isJa() && r[2] ? r[2] : r[0]) + (c ? '</span>' + c : '') + '</a>';
            }).join('');
          }
          // Community menu, private builds (2.63.0): a StarScope band above the charts, with links to the StarScope page
          // and the three newest StarScope matches as cards. Drawn from the index list the app already keeps.
          function scopeBand() {
            var sc = window.__tvScope, list = [];
            try { if (sc && AndroidHost.videoIndexOn && AndroidHost.videoIndexOn()) list = sc.newest(3); } catch (e) { list = []; }
            if (!sc) return '';
            var pill = function(label, path) { return '<a class="tv-sm-fi tv-ssb-b" tabindex="0" data-go="' + esc(path) + '" href="' + esc(absUrl(path)) + '">' + esc(label) + '</a>'; };
            var h = '<div style="margin:0 0 14px;padding:12px 14px;border-radius:12px;background:linear-gradient(135deg,#1A2433,#0F151C);border:2px solid #2A323C;">' +
              '<div style="display:flex;align-items:center;gap:10px;margin-bottom:10px;"><a class="tv-sm-fi tv-ssb-logo" tabindex="0" data-go="/mypage?tvscope=recent" href="' + esc(absUrl('/mypage?tvscope=recent')) + '"><svg width="30" height="30" viewBox="0 -13 60 60" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="#fff"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="#fff"/><path d="M33 12.5H40V27.5H33Z" fill="#fff"/><ellipse cx="40" cy="20" rx="4.5" ry="8.5" fill="#0F151C" stroke="#fff" stroke-width="1.4"/></g><path fill="#F4C242" d="M50.5 -13Q50.5 -4.5 59 -4.5Q50.5 -4.5 50.5 4Q50.5 -4.5 42 -4.5Q50.5 -4.5 50.5 -13Z"/><path d="M23 25L14 45M25 25L34 45M24 25V44" stroke="#fff" stroke-width="2.4" stroke-linecap="round" fill="none"/></svg>' +
              '<span style="font:900 18px Arial;letter-spacing:.06em;color:#fff;">STAR<span style="color:#F4C242;">SCOPE</span></span></a><span style="font:600 13px Arial;color:#9AA6B4;margin-left:4px;">' + esc(T('Map all the Stars in the World', '世界中のスターを地図に')) + '</span>' +
              '<span style="margin-left:auto;display:flex;gap:8px;">' + pill(T('Recently added', '新着'), '/mypage?tvscope=recent') + pill(T('Top rated', '高評価'), '/mypage?tvscope=top') + pill(T('All matches', 'すべての試合'), '/mypage?tvscope=all') + pill(T('Shows', '大会') + ' \u203a', '/mypage?tvscope=shows') + '</span></div>';
            if (list.length) {
              h += '<div style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;">';
              list.forEach(function(x) {
                var path = '/contents/' + x.id, th = x.v.th || '';
                h += '<a class="tv-sm-fi tv-ssb-c" tabindex="0" data-go="' + esc(path) + '" href="' + esc(absUrl(path)) + '" style="display:block;margin:0;padding:0;border-radius:8px;overflow:hidden;background:#1A1A1A;">' +
                  '<div style="height:0;padding-top:56.25%;background:#161F2A center/cover no-repeat;' + (th ? 'background-image:url(' + esc(th) + ');' : '') + '"></div><div class="tvsc-host">' + sc.card(x) + '</div></a>';
              });
              h += '</div>';
            }
            return h + '</div>';
          }
          // ---- Home shelf (2.78.0): the first three videos of New, Recently Watched and Watch Later, then every row the
          // site's home page has. All from what the TV already keeps: New and the row list from the last home page
          // visit, Recently Watched from the sheet's list (your build) or the home page's copy, Watch Later from My
          // Favorites. Opening the shelf asks nothing of the site.
          function hsItems(kind) {
            var out = [];
            try {
              if (kind === 'new') out = JSON.parse(lsGet('tvHomeNewV1') || '[]') || [];
              else if (kind === 'later') out = ((JSON.parse(lsGet('tvFavV1') || '{}') || {}).later || []).map(function(x) { return { href: x.href, title: x.title, bg: x.bg || '' }; });
              else if (kind === 'recent') {
                // your build: the sheet's list with the videos opened since in front (assets/recentsheet.js, 2.78.1)
                var rl = window.__tvRecent && window.__tvRecent.cached ? window.__tvRecent.cached() : null;
                if (rl) {
                  out = rl.map(function(x) { return { href: x.href, title: x.title, bg: x.bg || '' }; });
                } else {
                  var hc = JSON.parse(lsGet('tvHomeAcctV1') || '{}') || {};
                  out = (hc.recent || []).map(function(x) { return { href: x.href, title: x.title, bg: x.bgUrl || '' }; });
                }
              }
            } catch (e) { out = []; }
            return out.filter(function(x) { return x && x.href; }).slice(0, 3);
          }
          function hsCol(title, kind, allPath, empty) {
            var list = hsItems(kind), h = '<div class="tv-hs-col" data-hs="' + kind + '"><div class="tv-shl-t tv-hs-h">' + esc(title) + '</div>';
            if (!list.length) h += '<div class="tv-hs-empty">' + esc(empty) + '</div>';
            list.forEach(function(it) {
              h += '<a class="tv-sm-fi tv-hs-v" tabindex="0" data-go="' + esc(relHref(it.href)) + '" href="' + esc(absUrl(it.href)) + '">' +
                '<span class="tv-hs-im" style="' + (it.bg ? 'background-image:url(' + esc(it.bg) + ');' : '') + '"></span>' +
                '<span class="tv-hs-tt">' + esc((window.__tvVideoLine ? window.__tvVideoLine(it.href, it.title) : it.title) || 'Stardom World Video') + '</span></a>';   // 2.131.0: the StarScope names, or the English title
            });
            if (allPath) h += '<a class="tv-sm-fi tv-hs-all" tabindex="0" data-go="' + esc(allPath) + '" href="' + esc(absUrl(allPath)) + '">' + esc(T('View all', 'すべて見る')) + '</a>';
            return h + '</div>';
          }
          function relHref(h) { try { var u = new URL(h, BASE); return u.pathname + u.search; } catch (e) { return h; } }
          function homeShelfHtml() {
            // your build: refresh the sheet's Recently Watched list in the background for the next opening (at most every 10 min)
            // 2.78.1: when the answer comes back while the shelf is still open, the column is redrawn (not while it has focus).
            try {
              if (window.__tvRecent && window.__tvRecent.on) window.__tvRecent.get(function(list) {
                if (!list) return;
                var col = document.querySelector('#tv-sm-shelf .tv-hs-col[data-hs="recent"]');
                if (!col || col.contains(document.activeElement)) return;
                var fresh = hsCol(T('RECENTLY WATCHED', '最近視聴した動画'), 'recent', '/mypage?tvrecent=1', T('Nothing watched yet.', 'まだありません。'));
                if (col.outerHTML !== fresh) col.outerHTML = fresh;
              }, 600000);
            } catch (e) {}
            var rows = homeRows(), newAll = lsGet(NEW_KEY) || '/';
            var h = '<div class="tv-hs-top">' + fiHtml(T('Main page', 'メインページ'), '/') + '</div>';
            h += '<div class="tv-hs-cols">' +
              hsCol(T('NEW', '新着'), 'new', relHref(newAll), T('Open the main page once to fill this in.', 'メインページを一度開くと表示されます。')) +
              hsCol(T('RECENTLY WATCHED', '最近視聴した動画'), 'recent', '/mypage?tvrecent=1', T('Nothing watched yet.', 'まだありません。')) +
              hsCol(T('WATCH LATER', 'あとで見る'), 'later', '/mypage?tvfav=later', T('Nothing saved yet.', 'まだありません。')) +
              '</div>';
            var siteRows = rows.filter(function(r) { return hrefPath(r[1]) !== hrefPath(newAll); });
            if (siteRows.length) h += '<div class="tv-shl-t tv-hs-rowsh">' + esc(T('FEATURED', '特集')) + '</div><div class="tv-hs-rows">' + rowsHtml(siteRows) + '</div>';
            return h;
          }
          function fiHtml(label, path) {
            return '<a class="tv-sm-fi" tabindex="0" data-go="' + esc(path) + '" href="' + esc(absUrl(path)) + '">' + esc(label) + '</a>';
          }
          function rowsHtml(rows) {
            return rows.map(function(r) { return fiHtml(isJa() && r[2] ? r[2] : r[0], r[1]); }).join('');
          }
          function shelfBody(key) {
            var h = '', w = 760;
            if (key === 'shows') {
              var sl = showsList();
              var upList = schedUpcoming();
              var yrBlock = showsScope() ? '<div class="tv-shl-t" style="margin-top:12px">' + esc(T('ALL SHOWS BY YEAR', '年別の大会')) + '</div><div style="column-count:4;column-gap:8px;">' + rowsHtml(showYears()) + '</div>' : '';   // 2.129.0
              var past = '<div class="tv-shl-t">' + esc(T('PAST SHOWS', '過去の大会')) + '</div>' + ppvReplayBox() +
                '<div class="tv-shl-top">' + fiHtml(isJa() && sl[0][2] ? sl[0][2] : sl[0][0], sl[0][1]) + '</div>' +
                '<div class="tv-sch-pastcols">' + rowsHtml(sl.slice(1)) + '</div>' + yrBlock;
              if (!upList.length) {
                h = '<div class="tv-shl-t">' + esc(T('SHOWS', '番組')) + '</div>' +
                  '<div class="tv-shl-top">' + fiHtml(isJa() && sl[0][2] ? sl[0][2] : sl[0][0], sl[0][1]) + '</div>' +
                  '<div style="column-count:3;column-gap:8px;">' + rowsHtml(sl.slice(1)) + '</div>' + yrBlock;
              } else {
                w = 1200;
                h = '<div class="tv-sch-wrap"><div class="tv-sch-up"><div class="tv-shl-t">' + esc(T('UPCOMING SHOWS', '今後の大会')) + '</div>' +
                  schedTileHtml(upList[0]) +
                  (upList.length > 1 ? '<div class="tv-sch-then">' + esc(T('THEN', 'その後')) + '</div>' + upList.slice(1, 5).map(schedRowHtml).join('') : '') +
                  '</div><div class="tv-sch-sep"></div><div class="tv-sch-past">' + past + '</div></div>';
              }
            } else if (key === 'champs') {
              w = 1000;
              var ctop = '', col1 = '', col2 = '', cards = {}, LNO = ['world', 'wonder', 'goddess', 'artist', 'future', 'highspeed', 'newblood', 'kawaii'];
              var plateSvg = '<svg width="34" height="34" viewBox="0 0 24 24" fill="none" stroke="#F4C242" stroke-width="1.6" stroke-linejoin="round" aria-hidden="true"><path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"/></svg>';
              var lnCard = function(x) {
                var LN = null;
                try { LN = JSON.parse(AndroidHost.lineageJson(x.id)); } catch (e) { LN = null; }
                if (!LN || !LN.reigns || !LN.reigns.length) return '';
                var lr = LN.reigns[LN.reigns.length - 1], lw = lr.won.split('-'), nDef = lr.defCount != null ? lr.defCount : (lr.defences || []).length;
                var lDays = Math.max(0, Math.floor((Date.now() - Date.UTC(+lw[0], +lw[1] - 1, +lw[2])) / 86400000));
                var belt = ''; try { belt = AndroidHost.beltDataUri ? AndroidHost.beltDataUri(x.id) : ''; } catch (e) { belt = ''; }
                var pic = belt ? '<img class="tv-shl-fi" src="' + belt + '" alt="">' : '<span class="tv-shl-fi tv-shl-plate">' + plateSvg + '</span>';
                var who = lr.team ? lr.team : lr.champ, l2, l3;
                if (lr.end) { l2 = T('Vacant', '空位'); l3 = T('Last: ', '前王者: ') + who; }
                else {
                  l2 = who + ' · ' + T(lr.n + (lr.n % 100 >= 11 && lr.n % 100 <= 13 ? 'th' : ['th', 'st', 'nd', 'rd'][lr.n % 10 > 3 ? 0 : lr.n % 10]) + ' reign', '第' + lr.n + '代');
                  l3 = T('Day ' + lDays + ' · ' + nDef + (nDef === 1 ? ' defence' : ' defences'), lDays + '日目 · 防衛' + nDef + '回');
                }
                return '<a class="tv-sm-fi tv-shl-ft" tabindex="0" data-go="/mypage?tvch=' + x.id + '" href="' + esc(absUrl('/mypage?tvch=' + x.id)) + '">' + pic +
                  '<span class="tv-shl-fx"><span class="tv-shl-ft1">' + esc(isJa() && x.ja ? x.ja : x.name) + '</span>' +
                  '<span class="tv-shl-ft2">' + esc(l2) + '</span><span class="tv-shl-ft3">' + esc(l3) + '</span></span></a>';
              };
              champGroups().forEach(function(g) {
                var stardom = /stardom/i.test(g.name), njpw = /new japan/i.test(g.name), inner = '', njc = '';
                (g.items || []).forEach(function(x) {
                  if (x.id === 'any') { ctop = fiHtml(T('All championship matches', x.ja || 'すべての王座戦'), champPath(x)); return; }
                  if (x.id === 'other') return;   // not listed in the menu (still in the filter)
                  if (stardom) { var c = lnCard(x); if (c) cards[x.id] = c; else inner += fiHtml(isJa() && x.ja ? x.ja : x.name, champPath(x)); return; }
                  if (njpw) { var c2 = lnCard(x); if (c2) { njc += c2; return; } }   // New Japan titles with a lineage file get the same card
                  inner += fiHtml(isJa() && x.ja ? x.ja : x.name, champPath(x));
                });
                var head = '<div class="tv-shl-h">' + esc(String(isJa() && g.ja ? g.ja : g.name).toUpperCase()) + '</div>';
                if (stardom) {
                  var cs = LNO.filter(function(id) { return cards[id]; }).map(function(id) { return cards[id]; }).join('');
                  Object.keys(cards).forEach(function(id) { if (LNO.indexOf(id) < 0) cs += cards[id]; });
                  col1 += '<div class="tv-shl-blk">' + head + '<div class="tv-shl-cg">' + cs + inner + '</div></div>';
                } else if (inner || njc) {   // New Japan first, then Other Promotions (file order)
                  col2 += '<div class="tv-shl-blk">' + head + (njc ? '<div class="tv-shl-nc">' + njc + '</div>' : '') + (/other/i.test(g.name) ? '<div class="tv-shl-g2">' + inner + '</div>' : inner) + '</div>';
                }
              });
              h = '<div class="tv-shl-t">' + esc(T('CHAMPIONSHIPS', '王座')) + '</div>' +
                (ctop ? '<div class="tv-shl-top">' + ctop + '</div>' : '') + col1 +
                '<div class="tv-shl-cols">' + col2 + '</div>';
            } else if (key === 'matchtypes') {
              // Two jobs: every match type (always in view) and a compact Top Rated block (overall, by type, one card per era).
              w = 994;
              var mg = matchTypeGroups(), mcols = [mg.slice(0, 3), mg.slice(3, 5), mg.slice(5)], mhtml = '';
              mcols.forEach(function(cg) {
                mhtml += '<div>';
                cg.forEach(function(g) {
                  mhtml += '<div class="tv-shl-h">' + esc(String(isJa() && g.ja ? g.ja : g.name).toUpperCase()) + '</div>';
                  (g.items || []).forEach(function(x) {
                    mhtml += '<a class="tv-sm-fi tv-shl-mt" tabindex="0" data-go="' + esc(matchTypePath(x)) + '" href="' + esc(absUrl(matchTypePath(x))) + '">' + (window.__tvMatchIcon ? window.__tvMatchIcon(x.id) : '') + '<span>' + esc(isJa() && x.ja ? x.ja : x.name) + '</span></a>';
                  });
                });
                mhtml += '</div>';
              });
              var tmData = null, tmEras = [], ecnt = {};
              try { tmData = JSON.parse(AndroidHost.topMatchesJson()); } catch (e) { tmData = null; }
              try { tmEras = (JSON.parse(AndroidHost.erasJson()).eras || []); } catch (e) { tmEras = []; }
              var topHtml = '';
              if (tmData && tmData.matches && tmEras.length) {
                tmData.matches.forEach(function(m) { ecnt[m.e] = (ecnt[m.e] || 0) + 1; });
                var tOv = '/mypage?tvtop=overall', tTy = '/mypage?tvtop=type';
                topHtml = '<div class="tv-shl-t" style="margin-top:14px;">' + esc(T('TOP RATED', '高評価')) + '</div>' +
                  '<div class="tv-shl-g2" style="gap:8px;margin-bottom:8px;"><a class="tv-sm-fi tv-shl-all" tabindex="0" data-go="' + tOv + '" href="' + esc(absUrl(tOv)) + '">' + esc(T('Overall', '総合')) + '<span>' + tmData.matches.length + esc(T(' matches, best first', '試合・評価順')) + '</span></a>' +
                  '<a class="tv-sm-fi tv-shl-all tv-shl-all2" tabindex="0" data-go="' + tTy + '" href="' + esc(absUrl(tTy)) + '">' + esc(T('By match type', '試合形式別')) + '</a></div>';
                // (2.47.0) the era tiles are gone from the shelf: they no longer fit; the Top Rated page still has By era
              }
              // Community (2.83.0): its two charts, as links to the Community page, beside Top rated. No Top 10 list and
              // no pictures here, so opening Matches asks nothing of the site.
              var cmx = window.__tvComm, commHtml = '';
              if (cmx) {
                var cmW = cmx.url({ m: 'pc', w: 'a' }), cmF = cmx.url({ m: 'fc', w: 'a' });
                commHtml = '<div><div class="tv-shl-t" style="margin-top:14px;">' + esc(T('COMMUNITY', 'みんなの動画')) + '</div>' +
                  '<div class="tv-shl-g2" style="gap:8px;margin-bottom:8px;"><a class="tv-sm-fi tv-shl-all" tabindex="0" data-go="' + esc(cmW) + '" href="' + esc(absUrl(cmW)) + '">' + esc(T('Most watched', '再生数')) + '</a>' +
                  '<a class="tv-sm-fi tv-shl-all" tabindex="0" data-go="' + esc(cmF) + '" href="' + esc(absUrl(cmF)) + '">' + esc(T('Most favorited', 'お気に入り数')) + '</a></div></div>';
              }
              h = '<div class="tv-shl-t">' + esc(T('MATCH TYPES', '試合形式')) + '</div><div class="tv-shl-mcols">' + mhtml + '</div>' +
                (commHtml ? '<div style="display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:0 24px;align-items:start;"><div>' + topHtml + '</div>' + commHtml + '</div>' : topHtml);
            } else if (key === 'years') {
              w = 400;
              w = 1000;
              var eraList = [];
              try { eraList = (JSON.parse(AndroidHost.erasJson()).eras || []).slice().reverse(); } catch (e) { eraList = []; }
              var ecols = '';
              eraList.forEach(function(x) {
                var epath = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(x.seed || 'Stardom') + '&activetab=contents&page=1&tvera=' + x.n;
                var ycl = (x.yearChips || []).slice().reverse().map(function(y) { return fiHtml(y, window.__tvYearUrl ? window.__tvYearUrl(y) : '/contents/category/' + (y === '2020' ? '_2020' : y)); }).join('');
                ecols += '<div class="tv-shl-ecol"><a class="tv-sm-fi tv-shl-eh" tabindex="0" data-go="' + esc(epath) + '" href="' + esc(absUrl(epath)) + '"><span class="tv-shl-ek notranslate" translate="no">' + esc(x.kanji) + '</span><span class="tv-shl-ex"><span class="tv-shl-e1">' + esc(x.name) + '</span><span class="tv-shl-e2">' + esc(x.years) + '</span></span></a>' + ycl + '</div>';
              });
              h = '<div class="tv-shl-t">' + esc(T('YEARS & ERAS', '年別・時代')) + '</div><div class="tv-shl-top">' + '<a class="tv-sm-fi tv-shl-all" tabindex="0" data-go="' + esc(ERA_TEST[1]) + '" href="' + esc(absUrl(ERA_TEST[1])) + '">' + esc(T('All Years & Eras', 'すべての年と時代')) + '<span>' + esc(T('the overview page', '一覧ページ')) + '</span></a></div><div class="tv-shl-ec">' + ecols + '</div>';
            } else if (key === 'factions') {
              w = 440;
              var fl = '', ol = '';
              try {
                var d = JSON.parse(AndroidHost.factionsJson());
                var facs = (d.factions || []).slice().sort(function(a, b) { return String(a.name).localeCompare(String(b.name), 'en', { sensitivity: 'base' }); });
                // Titles held right now: a current champion (or a member of the champion team) from the lineage files. No request.
                var TSHORT = { world: 'World', wonder: 'Wonder', goddess: 'Goddess', artist: 'Artist', future: 'Future', highspeed: 'High Speed', newblood: 'NEW BLOOD', kawaii: 'Kawaii' };
                var curChamps = [];
                Object.keys(TSHORT).forEach(function(id) {
                  try {
                    var LN = JSON.parse(AndroidHost.lineageJson(id)), r = LN.reigns[LN.reigns.length - 1];
                    if (!r.end) curChamps.push({ id: id, who: String(r.champ).split(/\s*(?:&|,)\s*/).map(function(n) { return n.toLowerCase(); }) });
                  } catch (e) {}
                });
                facs.forEach(function(f) {
                  if (!f.members || !f.members.length || f.home === false) return;   // Unaffiliated is not listed
                  if (f.former) {
                    // Former factions: no logo, no titles; the years and the notable members.
                    var opath = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(f.search || f.name) + '&tvfaction=' + encodeURIComponent(f.id) + (window.AndroidHost && AndroidHost.categoriesOn && AndroidHost.categoriesOn() ? '&q%5Btype%5D=single' : '');
                    var olg = ''; try { olg = AndroidHost.factionLogo ? AndroidHost.factionLogo(f.id) : ''; } catch (e) { olg = ''; }
                    var ocp = f.captains || [];
                    var ol2 = (ocp.length ? T(ocp.length > 1 ? 'Captains: ' : 'Captain: ', '\u30ad\u30e3\u30d7\u30c6\u30f3: ') + ocp.join(', ') + ' \u00b7 ' : '') + f.members.length + T(f.members.length === 1 ? ' member' : ' members', '\u4eba');
                    var ol3 = (f.founded || '') + (f.disbanded ? '\u2013' + f.disbanded : '');
                    ol += '<a class="tv-sm-fi tv-shl-fc" tabindex="0" data-go="' + esc(opath) + '" href="' + esc(absUrl(opath)) + '">' + (olg ? '<img class="tv-shl-fcl" src="' + olg + '" alt="">' : '<span class="tv-shl-fcs"></span>') + '<span class="tv-shl-fcx"><span class="tv-shl-fc1 notranslate" translate="no">' + esc(f.name) + '</span><span class="tv-shl-fc2 tv-shl-fcld">' + esc(ol2) + '</span>' +
                      (ol3 ? '<span class="tv-shl-ft3">' + esc(ol3) + '</span>' : '') + '</span></a>';
                    return;
                  }
                  var lgo = ''; try { lgo = AndroidHost.factionLogo ? AndroidHost.factionLogo(f.id) : ''; } catch (e) { lgo = ''; }
                  var path = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(f.home === false ? f.members[0].search : (f.search || f.name)) + '&tvfaction=' + encodeURIComponent(f.id) + (window.AndroidHost && AndroidHost.categoriesOn && AndroidHost.categoriesOn() ? '&q%5Btype%5D=single' : '');
                  var nm2 = {}; f.members.forEach(function(m) { nm2[m.name.toLowerCase()] = 1; nm2[String(m.search).toLowerCase()] = 1; });
                  var held = curChamps.filter(function(c) { return c.who.some(function(n) { return nm2[n]; }); }).map(function(c) { return TSHORT[c.id]; });
                  var l2 = (f.captain ? T('Captain: ', 'キャプテン: ') + f.captain + ' · ' : '') + f.members.length + T(f.members.length === 1 ? ' member' : ' members', '人');
                  fl += '<a class="tv-sm-fi tv-shl-fc" tabindex="0" data-go="' + esc(path) + '" href="' + esc(absUrl(path)) + '">' +
                    (lgo ? '<img class="tv-shl-fcl" src="' + lgo + '" alt="">' : '') + '<span class="tv-shl-fcx"><span class="tv-shl-fc1 notranslate" translate="no">' + esc(f.name) + '</span>' +
                    '<span class="tv-shl-fc2">' + esc(l2) + '</span>' +
                    (held.length ? '<span class="tv-shl-ft3">' + esc(T('Titles held: ', '保持王座: ') + held.join(', ')) + '</span>' : '') + '</span></a>';
                });
              } catch (e) {}
              if (ol) {
                w = 900;
                h = '<div class="tv-shl-cf"><div><div class="tv-shl-t">' + esc(T('CURRENT FACTIONS', '現在のユニット')) + '</div><div>' + fl + '</div></div>' +
                  '<div><div class="tv-shl-t">' + esc(T('FORMER FACTIONS', '元ユニット')) + '</div><div>' + ol + '</div></div></div>';
              } else h = '<div class="tv-shl-t">' + esc(T('CURRENT FACTIONS', '現在のユニット')) + '</div><div>' + fl + '</div>';
            } else if (key === 'current') {
              w = 860;
              // Names in three columns with a portrait spotlight on the right (assets/wrspot.js; every build since 2.47.0, initials without the private photos).
              var spot = !!(window.__tvWrSpot && window.__tvWrSpot.on());
              var wl = wrLists(), tabs = [[T('CURRENT', '現役'), wl.cur], [T('PAST', '元所属'), wl.past]];
              if (wl.guest) tabs.push([T('GUESTS', 'ゲスト'), wl.guest]);
              h = '<div class="tv-shl-t">' + esc(T('WRESTLERS', '選手')) + '</div><div class="tv-shl-wtabs">' +
                tabs.map(function(tb, ti) { return '<a class="tv-sm-fi tv-shl-wtab' + (ti ? '' : ' tv-wtab-on') + '" tabindex="0" data-wtab="' + ti + '"><svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true">' + WR_ICONS[ti] + '</svg><span>' + esc(tb[0]) + '</span><span class="tv-wtab-n">' + tb[1].length + '</span></a>'; }).join('') + '</div>' +
                // Current keeps the spotlight; Past and Guests have none (no photos), so their names spread over five columns.
                tabs.map(function(tb, ti) { return '<div class="tv-shl-wl" data-wbody="' + ti + '" style="' + (ti ? 'display:none;' : '') + 'column-count:' + (ti ? (spot ? 5 : 4) : (spot ? 3 : 4)) + ';column-gap:10px;">' + wrRowsHtml(tb[1], ti === 0) + '</div>'; }).join('');
              if (spot) {
                w = 1000;
                h = '<div class="tv-wsp-wrap"><div class="tv-wsp-names">' + h + '</div>' + window.__tvWrSpot.html() + '</div>';
              }
            }
            else if (key === 'starscope') {
              // StarScope (2.83.0): the StarScope band as the Community flyout had it, then Log a show (card check,
              // builds with StarScope logging): the watched shows still to log, all of them, and the site's shows by year.
              w = 980;
              h = scopeBand();
              var sx = window.__tvScope;
              if (sx && sx.logOn && sx.logOn()) {
                var toLog = sx.toLog(), TEL20 = '<svg width="20" height="20" viewBox="0 -13 60 60" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="#F4C242"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="#F4C242"/><path d="M33 13 L45 9 L45 31 L33 27 Z" fill="#F4C242"/></g></svg>';
                h += '<div class="tv-shl-t" style="display:flex;align-items:center;gap:8px;">' + TEL20 + esc(T('LOG A SHOW', '大会を登録')) + '<span style="font-weight:600;letter-spacing:0;">· ' + esc(T("confirm a card from its thumbnails, no need to watch", 'サムネイルからカードを登録、再生は不要')) + '</span></div>';
                if (toLog.length) {
                  h += '<div class="tv-shl-g2" style="gap:8px 12px;margin-bottom:12px;">';
                  toLog.slice(0, 4).forEach(function(x) {
                    var dv = [x.date, x.venue].filter(Boolean).join(' · ');
                    var stt = x.logged ? T(x.logged + (x.total ? ' of ' + x.total : '') + ' logged · continue', x.logged + (x.total ? '/' + x.total : '') + '試合登録済み・続き') : T(x.watched + ' watched · none logged', x.watched + '試合視聴・未登録');
                    h += '<a class="tv-sm-fi tv-shl-ft" tabindex="0" data-go="' + esc(x.href) + '" href="' + esc(absUrl(x.href)) + '">' +
                      (x.th ? '<img class="tv-shl-fi" style="object-fit:cover;" src="' + esc(x.th) + '" alt="">' : '<span class="tv-shl-fi tv-shl-plate"></span>') +
                      '<span class="tv-shl-fx"><span class="tv-shl-ft1">' + esc(x.name) + '</span><span class="tv-shl-ft2">' + esc(dv) + '</span><span class="tv-shl-ft3">' + esc(stt.toUpperCase()) + '</span></span></a>';
                  });
                  h += '</div>';
                }
                var allLog = '/mypage?tvscope=log';
                h += '<div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;"><a class="tv-sm-fi tv-shl-all" tabindex="0" data-go="' + allLog + '" href="' + esc(absUrl(allLog)) + '">' + esc(toLog.length ? T('All ' + toLog.length + ' shows to log', '登録する大会 ' + toLog.length) : T('Log a show', '大会を登録')) + (toLog.length ? '<span>' + esc(T('watched, not logged', '視聴済み・未登録')) + '</span>' : '') + '</a>' +
                  '<span style="font:700 13px Arial;letter-spacing:1px;color:#9aa6b4;margin:0 4px 0 10px;">' + esc(T('BY YEAR', '年別')) + '</span>';
                (sx.years() || []).slice(0, 4).forEach(function(y) { var yp = '/mypage?tvscope=log&y=' + y; h += '<a class="tv-sm-fi tv-ssb-b" tabindex="0" data-go="' + esc(yp) + '" href="' + esc(absUrl(yp)) + '">' + esc(y) + '</a>'; });
                h += '<a class="tv-sm-fi tv-ssb-b" tabindex="0" data-go="' + allLog + '" href="' + esc(absUrl(allLog)) + '">' + esc(T('Earlier', 'それ以前')) + ' \u203a</a></div>';
              }
            }
            else if (key === 'community') {
              w = 980;
              var cm = window.__tvComm;
              if (cm) {
                var cy = new Date().getFullYear();
                var cmRows = function(m) {
                  return fiHtml(T('This month', '今月'), cm.url({ m: m, w: 'm' })) + fiHtml(T('This year', '今年'), cm.url({ m: m, w: 'y' })) + fiHtml(T('All time', '全期間'), cm.url({ m: m, w: 'a' }));
                };
                var cmYears = '';
                for (var yy = cy; yy > cy - 4; yy--) cmYears += fiHtml(String(yy), cm.url({ m: 'pc', w: 'yr', y: String(yy) }));
                var cmHome = cm.url({ m: 'pc', w: 'a' });
                h = '<a class="tv-sm-fi tv-fv-open" tabindex="0" data-go="' + esc(cmHome) + '" href="' + esc(absUrl(cmHome)) + '"><span style="font-size:24px;color:#F4C242">&#9733;</span><span class="tv-fv-l"><b>' + esc(T('Open Community', 'コミュニティを開く')) + '</b></span></a>' +
                  scopeBand() +
                  '<div class="tv-cm3">' + cm.top10Html() +
                    '<div><div class="tv-shl-blk"><div class="tv-shl-h">' + esc(T('MOST WATCHED', '再生数')) + '</div>' + cmRows('pc') + '</div>' +
                      '<div class="tv-shl-blk"><div class="tv-shl-h">' + esc(T('MOST FAVORITED', 'お気に入り数')) + '</div>' + cmRows('fc') + '</div></div>' +
                  '</div>';
              }
            }
            else if (key === 'tagteams') {
              w = 1000;
              try { h = window.__tvTeams ? window.__tvTeams.shelfHtml() : ''; } catch (e) { h = ''; }
            }
            else if (key === 'favs') {
              w = 1000;
              try { h = window.__tvFav ? window.__tvFav.shelfHtml() : ''; } catch (e) { h = ''; }
            }
            else if (key === 'home') {
              w = 1100;
              h = homeShelfHtml();
            }
            else {
              var lists = { home: [T('HOME', 'ホーム'), homeList()], champs: [T('CHAMPIONSHIPS', '王座'), CHAMPS], favs: [T('MY FAVORITES', 'お気に入り'), FAVS], community: [T('COMMUNITY', 'みんなの動画'), COMMUNITY], acct: [T('ACCOUNT', 'アカウント'), null] };
              var L = lists[key];
              if (L) {
                w = (key === 'champs' || key === 'home') ? 440 : 360;
                var body = '';
                if (key === 'acct') {
                  var al = window.__tvMenuAcct || [];
                  al.forEach(function(l, i) { body += '<a class="tv-sm-fi" tabindex="0" data-acctlink="' + i + '">' + esc(xl(l.label)) + '</a>'; });
                  if (window.AndroidHost && AndroidHost.showGuide) body += '<a class="tv-sm-fi" tabindex="0" data-guide="1">' + esc(T('Instructions', '使い方')) + '</a>';
                  // Anonymous usage stats (PostHog, docs/USAGE_METRICS.md): OK switches it on or off in place.
                  var mst = ''; try { mst = AndroidHost.metricsState ? AndroidHost.metricsState() : ''; } catch (x) { mst = ''; }
                  if (mst) body += '<a class="tv-sm-fi" tabindex="0" data-metrics="' + mst + '">' + esc(metricsLabel(mst)) + '</a>';
                  // Favorites sync (private builds): the main TV sends its whole set once; OK twice to confirm.
                  if (window.__tvFavSync && window.__tvFavSync.on) body += '<a class="tv-sm-fi" tabindex="0" data-favsend="1">' + esc(T('Send this TV’s favorites to sync', 'このテレビのお気に入りを同期に送信')) + '</a>';
                  if (!al.length) body += '<a class="tv-sm-fi" tabindex="0" data-go="/mypage" href="' + BASE + '/mypage">' + esc(T('My page', 'マイページ')) + '</a>';
                } else body = rowsHtml(L[1]);
                h = '<div class="tv-shl-t">' + esc(L[0]) + '</div><div>' + body + '</div>';
              }
            }
            return { html: h, width: w };
          }
          function fiItems() { return shelfEl ? Array.prototype.slice.call(shelfEl.querySelectorAll('.tv-sm-fi')).filter(function(e) { return e.offsetParent !== null; }) : []; }
          function closeShelf(refocus) {
            if (shelfEl && shelfEl.parentNode) shelfEl.parentNode.removeChild(shelfEl);
            shelfEl = null;
            var r = shelfRow; shelfRow = null;
            if (refocus && r && r.isConnected) focusItem(r);
          }
          function openShelf(key, row) {
            closeShelf(false);
            var b = shelfBody(key);
            if (!b.html) return;
            shelfRow = row;
            shelfEl = document.createElement('div');
            shelfEl.id = 'tv-sm-shelf';
            shelfEl.setAttribute('translate', 'no');
            shelfEl.classList.add('notranslate');
            shelfEl.innerHTML = b.html;
            shelfEl.style.width = Math.min(b.width, window.innerWidth - 430 - 16) + 'px';
            shelfEl.style.maxHeight = (window.innerHeight - 24) + 'px';
            document.body.appendChild(shelfEl);
            try { if (window.__tvFav) window.__tvFav.decorate(shelfEl, key); } catch (e) {}
            try { if (key === 'current' && window.__tvWrSpot) window.__tvWrSpot.attach(shelfEl); } catch (e) {}
            if (key === 'current') rosterCheck();
            if (key === 'current') {
              var wts = shelfEl.querySelectorAll('.tv-shl-wtab'), wbs = shelfEl.querySelectorAll('[data-wbody]');
              Array.prototype.forEach.call(wts, function(t, ti) {
                var show = function() {
                  Array.prototype.forEach.call(wbs, function(bd, bi) { bd.style.display = bi === ti ? '' : 'none'; });
                  Array.prototype.forEach.call(wts, function(u, ui) { u.classList.toggle('tv-wtab-on', ui === ti); });
                  var sp = shelfEl.querySelector('.tv-wsp'); if (sp) sp.style.display = ti ? 'none' : '';   // Past and Guests: no spotlight
                };
                t.addEventListener('focus', show);
                t.addEventListener('click', function(ev) { ev.preventDefault(); show(); });
              });
            }
            // Faction cards: every card as tall as the tallest, so the current and former columns line up row by row.
            if (key === 'factions') {
              var fcs = shelfEl.querySelectorAll('.tv-shl-fc'), mh = 0, q;
              for (q = 0; q < fcs.length; q++) mh = Math.max(mh, fcs[q].getBoundingClientRect().height);
              if (mh) for (q = 0; q < fcs.length; q++) fcs[q].style.minHeight = Math.ceil(mh) + 'px';
            }
            var rr = row.getBoundingClientRect();
            shelfEl.style.top = Math.max(12, Math.min(rr.top, window.innerHeight - shelfEl.offsetHeight - 12)) + 'px';
            var list = fiItems(), first = list[0];
            list.forEach(function(a) { try { if (new URL(a.href).pathname + new URL(a.href).search === location.pathname + location.search) first = a; } catch (e) {} });
            if (first) focusItem(first);
          }
          function shelfMove(dir) {
            var list = fiItems(), cur = document.activeElement;
            if (list.indexOf(cur) === -1) { if (list[0]) focusItem(list[0]); return true; }
            var cr = cur.getBoundingClientRect(), cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
            // A bar that spans most of the shelf (All championship matches) has its centre between the columns, so
            // Down used to jump to whatever sat nearest that point (AEW) and Right/Left to a card. Aim from its left
            // end instead, let Right stay put and Left close the shelf.
            var shW = shelfEl.getBoundingClientRect().width;
            if (cr.width > shW * 0.6) {
              if (dir === 'right') return true;
              if (dir === 'left') return false;
              if (dir === 'down' || dir === 'up') cx = cr.left + 120;
            }
            var best = null, bs = 1e9, rowBest = null, rowBs = 1e9;
            list.forEach(function(it) {
              if (it === cur) return;
              var r = it.getBoundingClientRect();
              var dx = r.left + r.width / 2 - cx, dy = r.top + r.height / 2 - cy, prim, orth;
              if (dir === 'right' || dir === 'left') {
                // Straight across first: an item that shares most of this one's row (the buttons of the featured
                // shows) beats a nearer one that sits above or below it.
                var ov = Math.min(r.bottom, cr.bottom) - Math.max(r.top, cr.top);
                if (ov > 0.5 * Math.min(r.height, cr.height) && (dir === 'right' ? dx > 4 : dx < -4)) {
                  var adx = Math.abs(dx);
                  if (adx < rowBs) { rowBs = adx; rowBest = it; }
                }
              }
              // A wide bar above or below (All Tag Teams over My Tag Teams) counts as straight down when it spans
              // this point, not by its far-off centre.
              var spanDx = r.width > shW * 0.6 ? Math.max(0, r.left - cx, cx - r.right) : Math.abs(dx);
              if (dir === 'down') { if (dy <= 4) return; prim = dy; orth = spanDx; }
              else if (dir === 'up') { if (dy >= -4) return; prim = -dy; orth = spanDx; }
              else if (dir === 'right') { if (dx <= 4) return; prim = dx; orth = Math.abs(dy); }
              else { if (dx >= -4) return; prim = -dx; orth = Math.abs(dy); }
              var sc = prim + orth * 2;
              if (sc < bs) { bs = sc; best = it; }
            });
            // Coming from a list, land on the open tab rather than whichever tab sits nearest.
            var wtOn = shelfEl.querySelector('.tv-shl-wtab.tv-wtab-on');
            if (wtOn && cur.getAttribute('data-wtab') === null) {
              if (best && best.getAttribute('data-wtab') !== null) best = wtOn;
              if (rowBest && rowBest.getAttribute('data-wtab') !== null) rowBest = null;
            }
            if (rowBest) { focusItem(rowBest); return true; }
            if (best) { focusItem(best); return true; }
            return false;
          }
          function activate(el) {
            if (el.getAttribute('data-shelf')) { openShelf(el.getAttribute('data-shelf'), el); return; }
            if (el.getAttribute('data-grp')) {
              var g = el.parentNode;
              var was = g.classList.contains('tv-sm-expanded');
              collapseAll(null);
              if (!was) { g.classList.add('tv-sm-expanded'); }
              focusItem(el);
              return;
            }
            if (el.getAttribute('data-homegrp')) {
              var hg2 = el.parentNode, hw2 = hg2.classList.contains('tv-sm-expanded');
              collapseAll(null);
              if (!hw2) hg2.classList.add('tv-sm-expanded');
              focusItem(el);
              return;
            }
            if (el.getAttribute('data-go')) { go(el.getAttribute('data-go')); return; }

            if (el.getAttribute('data-lang')) {
              var next = isJa() ? 'en' : 'ja';
              // the page reloads in the new language; the menu is opened again as soon as the new page appears
              lsSet(REOPEN_KEY, String(Date.now()));
              if (window.AndroidHost && typeof window.AndroidHost.toggleLanguage === 'function') window.AndroidHost.toggleLanguage(next);
              return;
            }
            if (el.getAttribute('data-acctlink')) {
              var l = (window.__tvMenuAcct || [])[parseInt(el.getAttribute('data-acctlink'), 10)];
              closeMenu();
              // On a shell page the link itself isn't there: a plain link opens its address; anything else (such as
              // Log out, which the site handles its own way) opens the site's My page, where it can be chosen.
              if (l && l.el) l.el.click();
              else if (l) window.location.href = l.href || (BASE + '/mypage');
              return;
            }
            if (el.getAttribute('data-acct')) {
              var key = document.querySelector('.box-dropdown-key');
              closeMenu();
              if (key) key.click(); else window.location.href = BASE + '/mypage';
              return;
            }
          }

          function stop(e) { e.preventDefault(); e.stopPropagation(); }



          function cardRect(a) {
            var c = a.closest('.content-list-item, article') || a;
            return c.getBoundingClientRect();
          }
          function atLeftEdge(ae) {
            if (!ae || ae === document.body || ae === document.documentElement) return true;
            if (ae.classList.contains('tv-hero-card')) return true;   // Left on the banner opens the menu (Right still changes slides)
            if (ae.classList.contains('tv-card')) return !ae.previousElementSibling;
            if (ae.classList.contains('tv-thumbnail-link')) {
              var r = cardRect(ae);
              var min = r.left;
              Array.prototype.forEach.call(document.querySelectorAll('a.tv-thumbnail-link'), function(a) {
                if (a.closest('.slick-cloned')) return;
                var rr = cardRect(a);
                if (rr.width > 0 && rr.height > 0 && Math.abs(rr.top - r.top) < r.height && rr.left < min) min = rr.left;
              });
              return r.left <= min + 12;
            }
            return false;
          }

          if (window.__tvSub) window.__tvSub('mRoster');
          window.addEventListener('keydown', function(e) {
            var k = e.keyCode;
            if (isOpen && shelfEl) {
              if (k === 40) { stop(e); shelfMove('down'); }
              else if (k === 38) { stop(e); shelfMove('up'); }
              else if (k === 39) { stop(e); shelfMove('right'); }
              else if (k === 37) { stop(e); if (!shelfMove('left')) closeShelf(true); }
              else if (k === 27) { stop(e); closeShelf(true); }
              else if (k === 13 || k === 23 || k === 32) {
                var fa = document.activeElement;
                if (fa && fa.classList && fa.classList.contains('tv-sm-fi')) {
                  stop(e);
                  if (fa.getAttribute('data-guide')) { closeShelf(false); closeMenu(); try { AndroidHost.showGuide(); } catch (x) {} }
                  else if (fa.getAttribute('data-metrics')) {
                    var nm = fa.getAttribute('data-metrics');
                    try { nm = AndroidHost.setMetricsOn(nm !== 'on'); } catch (x) {}
                    if (nm) { fa.setAttribute('data-metrics', nm); fa.textContent = metricsLabel(nm); }
                  }
                  else if (fa.getAttribute('data-favsend')) { try { window.__tvFavSync.sendAll(fa); } catch (x) {} }
                  else if (fa.getAttribute('data-acctlink')) { var al = fa.getAttribute('data-acctlink'); closeShelf(false); activate({ getAttribute: function(n) { return n === 'data-acctlink' ? al : null; } }); }
                  else if (fa.getAttribute('data-wtab')) { /* the list already switched when the tab got focus */ }
                  else if (fa.getAttribute('data-ppv')) { ppvAct(fa.getAttribute('data-id'), fa.getAttribute('data-ppv')); }
                  else if (fa.getAttribute('data-ev')) { evOpen(fa.getAttribute('data-ev')); }
                  else if (fa.getAttribute('data-rem')) { schedToggleRem(fa.getAttribute('data-rem')); }
                  else go(fa.getAttribute('data-go'));
                }
              }
              return;
            }
            if (!isOpen) {
              if (k !== 37) return;
              var ae0 = document.activeElement;
              var tag = ae0 && ae0.tagName;
              if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
              if (isDetail() && !(ae0 && ae0.classList && (ae0.classList.contains('tv-thumbnail-link') || ae0.classList.contains('tv-card')))) return;
              if (atLeftEdge(ae0)) { stop(e); openMenu(); }
              return;
            }
            var ae = document.activeElement;
            var inInput = !!(ae && ae.tagName === 'INPUT' && ae.type !== 'submit' && ae.closest && ae.closest('.tv-sm-search'));
            if (k === 40) { stop(e); move(1); return; }
            if (k === 38) { stop(e); move(-1); return; }
            if (k === 39) {
              if (inInput && ae.value && ae.selectionStart < ae.value.length) return;   // let the cursor move inside typed text
              if (inInput) { var askB = panel.querySelector('.tv-sm-ask'); if (askB) { stop(e); focusItem(askB); return; } }   // 3.2.4: the box's Right: the Ask icon
              if (ae && ae.getAttribute && ae.getAttribute('data-homegrp')) {
                stop(e);
                var hg = ae.parentNode, hwas = hg.classList.contains('tv-sm-expanded');
                collapseAll(null);
                if (!hwas) hg.classList.add('tv-sm-expanded');
                return;
              }
              if (ae && ae.getAttribute && ae.getAttribute('data-shelf')) { stop(e); openShelf(ae.getAttribute('data-shelf'), ae); return; }
              stop(e); closeMenu(); return;
            }
            if (k === 37) {
              if (inInput && ae.value && ae.selectionStart > 0) return;
              stop(e);
              if (ae && ae.classList && ae.classList.contains('tv-sm-ask')) { focusItem(panel.querySelector('.tv-sm-search')); return; }   // 3.2.4: the Ask icon's Left: the box
              if (ae && ae.classList && ae.classList.contains('tv-sm-sub')) {
                var par = ae.parentNode.parentNode;
                var head = par && par.firstElementChild;
                if (head) { par.classList.remove('tv-sm-expanded'); focusItem(head); }
              } else if (ae && ae.parentNode && ae.parentNode.classList && ae.parentNode.classList.contains('tv-sm-expanded')) {
                ae.parentNode.classList.remove('tv-sm-expanded');
              } else if (ae && panel && panel.contains(ae)) {
                // on a top-level row with nothing open: Left puts the menu away (like Right and Back)
                closeMenu();
              }
              return;
            }
            if (k === 27) { stop(e); closeMenu(); return; }
            if (k === 13 || k === 23 || k === 32 && !inInput) {
              // the app's own box (app-drawn pages): Enter searches here
              if (inInput && ae.id === 'tv-sm-q' && k === 13) { stop(e); submitSearch(); return; }
              if (inInput) return;   // the site's own search box: OK opens the keyboard, Enter searches, as it always did
              if (ae && panel && panel.contains(ae)) { stop(e); activate(ae); }
            }
          }, true);

          // The always-visible edge tab and the first-launch hint.
          function addCues() {
            if (document.getElementById('tv-sm-tab')) return;
            var host = document.body || document.documentElement;
            var tab = document.createElement('div');
            tab.id = 'tv-sm-tab';
            tab.setAttribute('aria-hidden', 'true');
            tab.innerHTML = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#F4C242" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><path d="M9 6l6 6-6 6"/></svg>';
            host.appendChild(tab);
            var shown = parseInt(lsGet(HINT_KEY) || '0', 10) || 0;
            if (isHome() && shown < 3) {
              lsSet(HINT_KEY, String(shown + 1));
              var hint = document.createElement('div');
              hint.id = 'tv-sm-hint';
              hint.className = 'notranslate';
              hint.setAttribute('translate', 'no');
              hint.textContent = '◀  ' + T('Press Left for the menu', '左キーでメニュー');
              host.appendChild(hint);
              setTimeout(function() { hint.style.opacity = '0'; }, 12000);
              setTimeout(function() { if (hint.parentNode) hint.parentNode.removeChild(hint); }, 13000);
            }
          }
          // The "New" entry in Shows opens wherever the home page's New row sends its View All tile: remembered
          // from the home page, which is where that row is drawn.
          function rememberNewHref() {
            var grid = document.getElementById('tv-test-grid');
            if (!grid) return false;
            var rows = grid.querySelectorAll('.tv-grid-row:not(#tv-live-row)');
            if (!rows.length) return false;
            var tiles = rows[0].querySelectorAll('a.tv-card.notranslate');
            var last = tiles.length ? tiles[tiles.length - 1] : null;
            if (last && last.href) lsSet(NEW_KEY, last.href);
            // The menu's Home list is saved by the home page itself from every site row (2.77.0), since the page now only
            // draws the first one; nothing more to note here.
            return true;
          }
          if (isHome()) {
            var nhTries = 0;
            var nhTimer = setInterval(function() {
              nhTries++;
              if (rememberNewHref() || nhTries > 40) clearInterval(nhTimer);
            }, 1000);
            setTimeout(function() { homeRows(); }, 2500);
            // once the page has been translated, read the rows again to learn the other language's names
            setTimeout(rememberNewHref, 8000);
            setTimeout(rememberNewHref, 16000);
          }
          if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', addCues);
          else addCues();

          // A page title in the home-row style (gold bar + large white text) at the top of every destination page.
          function pageTitleText() {
            var loc = location;
            var params = new URLSearchParams(loc.search);
            var h1 = document.querySelector('h1.ttl-lg, .box-content > h1, h1');
            var h1t = h1 ? (h1.textContent || '').replace(/\s+/g, ' ').trim() : '';
            var docT = (document.title || '').replace(/\s*[|\uFF5C\-]\s*Stardom World.*$/i, '').trim();
            var fallback = (h1t && !/^(search|検索結果?|検索)$/i.test(h1t)) ? h1t : docT;
            // A wrestler's page (assets/wrestler.js), filtered or not, is titled with their name, as a tag team page is.
            var wn = window.__tvWrestlerName;
            if (wn && loc.pathname === '/contents/search') return isJa() ? (JA_NAMES[wn] || wn) : wn;
            var all = [].concat(showsList(), homeRows(), staticHomeRows(), CHAMPS, FAVS, COMMUNITY, wrestlers(CURRENT_W), wrestlers(PAST_W), yearsList());
            for (var i = 0; i < all.length; i++) {
              var u = new URL(all[i][1], BASE);
              if (u.pathname !== loc.pathname) continue;
              if (u.pathname === '/contents/search') {
                var up = u.searchParams;
                if ((up.get('s') || '') !== (params.get('s') || '')) continue;
                if ((up.get('q[keyword]') || '') !== (params.get('q[keyword]') || '')) continue;
              }
              return isJa() ? (all[i][2] || fallback) : all[i][0];
            }
            if (isJa()) return fallback;
            var kw = params.get('q[keyword]');
            if (loc.pathname === '/contents/search' && kw) return 'Search: ' + kw;
            return fallback;
          }
          function addPageTitle() {
            var p = location.pathname;
            if (isHome() || isDetail() || p.indexOf('/login') === 0) return true;
            if (!document.body) return false;
            var el = document.getElementById('tv-page-title');
            var txt = pageTitleText();
            if (!txt) return false;
            if (!el) {
              el = document.createElement('div');
              el.id = 'tv-page-title';
              el.className = 'notranslate';
              el.setAttribute('translate', 'no');
              el.innerHTML = '<span class="tv-pt-bar"></span><span class="tv-pt-txt"></span>';
              document.body.insertBefore(el, document.body.firstChild);
            }
            var t = el.querySelector('.tv-pt-txt');
            if (t.textContent !== txt) t.textContent = txt;
            // line the title up with the left edge of the first video card
            var card = document.querySelector('a.tv-thumbnail-link');
            var c = card ? (card.closest('.content-list-item, article') || card) : null;
            var left = c ? c.getBoundingClientRect().left + window.scrollX : 0;
            el.style.paddingLeft = (left > 16 ? left : 40) + 'px';
            return true;
          }
          var ptTries = 0;
          var ptTimer = setInterval(function() {
            ptTries++;
            addPageTitle();
            if (ptTries > 25) clearInterval(ptTimer);
          }, 800);
          if (window.__tvSub) window.__tvSub('mCues');
        })();
    """.trimIndent()

    // Video (detail) pages: a title bar above the player, and Up from the first row of related videos to the player.
    private val playerPageJs = """
        (function(){
          if (window.__tvPlayerPage) return;
          if (!/^\/(set\/[0-9]+\/)?contents\/[0-9]+/.test(location.pathname)) return;
          window.__tvPlayerPage = true;

          function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
          function playerFrame() { return document.querySelector('iframe[src*="vimeo.com"], iframe[src*="player"]'); }
          function focusPlayer() {
            var f = playerFrame();
            if (!f) return false;
            try { f.focus(); } catch (e) {}
            try { f.scrollIntoView({ block: 'center' }); } catch (e) {}
            return true;
          }
          function menuOpen() { return document.documentElement.classList.contains('tv-sm-open'); }

          // After leaving full screen the player's picture can stay offset inside its frame until the frame is
          // resized; nudge the frame's width and put it back so the player lays itself out again.
          window.__tvRefitPlayer = function() {
            var f = playerFrame();
            if (!f) return;
            try { window.dispatchEvent(new Event('resize')); } catch (e) {}
            var w = f.style.width;
            var r = f.getBoundingClientRect();
            if (r.width < 10) return;
            f.style.width = Math.round(r.width - 2) + 'px';
            setTimeout(function() {
              f.style.width = w;
              try { window.dispatchEvent(new Event('resize')); } catch (e) {}
            }, 150);
          };

          var st = document.createElement('style');
          st.id = 'tv-player-style';
          st.textContent = [
            '#tv-player-bar{display:flex;align-items:center;gap:22px;box-sizing:border-box;padding:30px 40px 20px 40px;background:#0B1118;font-family:Arial,Helvetica,sans-serif;color:#ffffff;}',
            '#tv-player-bar .tv-pb-bar{flex:0 0 auto;width:10px;height:42px;background:#F4C242;}',
            '#tv-player-bar .tv-pb-title{font:400 32px Arial,Helvetica,sans-serif;line-height:1.2;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;}',
          ].join('\n');
          (document.head || document.documentElement).appendChild(st);

          function titleText() {
            var el = document.querySelector('.content-ttl-wrap h1, .content-ttl-wrap h2, h1.ttl-lg, h1, h2.ttl-md');
            var t = el ? (el.textContent || '').replace(/\s+/g, ' ').trim() : '';
            var d = (document.title || '').replace(/\s*[|｜\-]\s*Stardom World.*$/i, '').trim();
            return t || d;
          }

          var bar = null;
          function addBar() {
            if (!document.body) return;
            if (!bar) {
              bar = document.createElement('div');
              bar.id = 'tv-player-bar';
              bar.innerHTML = '<span class="tv-pb-bar"></span><span class="tv-pb-title"></span>';
              document.body.insertBefore(bar, document.body.firstChild);
            }
            // A video logged in StarScope (2.65.0, private builds): match number, show, date and venue above the names,
            // with the event and the StarScope mark on the right (assets/scopeplayer.js builds it). Never the result.
            var sc = null;
            try { sc = window.__tvScopeTitle ? window.__tvScopeTitle() : null; } catch (e) { sc = null; }
            if (sc) {
              if (bar.__tvScope !== sc.key) { bar.__tvScope = sc.key; bar.className = 'tv-pb-scope notranslate'; bar.setAttribute('translate', 'no'); bar.innerHTML = sc.html; }
              return;
            }
            var tt = bar.querySelector('.tv-pb-title');
            var txt = titleText();
            if (txt && tt.textContent !== txt) tt.textContent = txt;
          }
          window.__tvPlayerTitle = addBar;
          addBar();
          var barTries = 0;
          var barTimer = setInterval(function() { barTries++; addBar(); if (barTries > 40) clearInterval(barTimer); }, 1000);

          // Up from the first row of related videos goes to the player.
          window.addEventListener('keydown', function(e) {
            if (e.keyCode !== 38 || menuOpen()) return;
            var ae = document.activeElement;
            if (!ae || !ae.classList || !(ae.classList.contains('tv-thumbnail-link') || ae.classList.contains('tv-card'))) return;
            var c = ae.closest('.content-list-item, article, a.tv-card') || ae;
            var fr = c.getBoundingClientRect();
            var above = false;
            Array.prototype.forEach.call(document.querySelectorAll('a.tv-thumbnail-link, .tv-related-row a.tv-card'), function(a) {
              if (a.closest('.slick-cloned')) return;
              var cc = a.closest('.content-list-item, article, a.tv-card') || a;
              var r = cc.getBoundingClientRect();
              if (r.width > 0 && r.height > 0 && fr.top - r.top > fr.height * 0.5) above = true;
            });
            if (above) return;
            if (window.__tvFocusBar && window.__tvFocusBar()) { e.preventDefault(); e.stopPropagation(); }
            else if (focusPlayer()) { e.preventDefault(); e.stopPropagation(); }
          }, true);
        })();
    """.trimIndent()

    // Video pages: every related-videos row is rebuilt with the same markup and styles as the main page rows
    // (so the main page's own keyboard handling drives it: one card per press, focus follows the scroll,
    // View All as the last tile). The site's carousel stays in the page, hidden, because play-next reads it.
    private val relatedRowJs = """
        (function(){
          if (window.__tvRelatedRows) return;
          if (!/^\/(set\/[0-9]+\/)?contents\/[0-9]+/.test(location.pathname)) return;
          window.__tvRelatedRows = true;

          var st = document.createElement('style');
          st.textContent = '.box-related-content.tv-related-done > .ttl-wrap, .box-related-content.tv-related-done > .content-list{display:none !important;} .tv-related-row a.tv-card:focus{transform:none !important;}';
          (document.head || document.documentElement).appendChild(st);

          // Same values as the main page rows.
          var cardCss = 'flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); background:#1a1a1a; border-radius:8px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:block;';
          var imgCss = 'width:100%; aspect-ratio:16/9; height:auto; min-height:165px; background:#172029; background-size:cover; background-position:center; display:flex; align-items:center; justify-content:center; color:#F4C242; font-size:20px; font-weight:bold; border-radius:8px 8px 0 0;';
          var titleCss = 'word-break:normal; overflow-wrap:break-word; hyphens:none; padding:12px 14px; color:#fff; font-size:15px; font-weight:bold; display:-webkit-box; -webkit-line-clamp:4; -webkit-box-orient:vertical; overflow:hidden; text-overflow:ellipsis; line-height:1.45em; min-height:5.8em; max-height:6.2em; box-sizing:border-box;';

          function esc(t) {
            return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
          }
          function clean(txt) {
            return String(txt || '').replace(/月額見放題/g, '')
              .replace(/Unlimited viewing for a monthly fee/gi, '')
              .replace(/Monthly subscription available/gi, '')
              .replace(/Monthly subscription/gi, '')
              .replace(/Registration date\s*[:：]?\s*\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/gi, '')
              .replace(/登録日\s*[:：]?\s*\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/gi, '')
              .replace(/Registration date\s*[:：]?/gi, '')
              .replace(/登録日\s*[:：]?/g, '')
              .replace(/\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/g, '')
              .replace(/\s+/g, ' ').trim();
          }

          function build(sec) {
            var c = sec.querySelector('.js-list-slide');
            if (!c) return false;
            var items = Array.from(c.querySelectorAll('.content-list-item')).filter(function(el) {
              return !el.classList.contains('slick-cloned') && !el.closest('.slick-cloned');
            });
            var cards = [];
            var seen = {};
            items.forEach(function(item) {
              var link = item.querySelector('a[href*="/contents/"], a[href*="/set/"]');
              if (!link || !link.href || seen[link.href]) return;
              seen[link.href] = true;
              var thumbInner = item.querySelector('.content-thumbnail-box-inner, [style*="background-image"]');
              var imgEl = item.querySelector('img');
              var titleBox = item.querySelector('h3, .ttl-xs, .content-info-box');
              var bg = '';
              if (thumbInner) {
                var b = thumbInner.style.backgroundImage || getComputedStyle(thumbInner).backgroundImage;
                var m = b && b.match(/url\(['"]?(.*?)['"]?\)/);
                if (m && m[1]) bg = m[1];
              }
              if (!bg && imgEl) bg = imgEl.src;
              cards.push({ href: link.href, title: clean(titleBox ? titleBox.textContent : '') || 'Stardom World Video', bg: bg });
            });
            if (!cards.length) return false;

            var head = sec.querySelector('.ttl-wrap h2, .ttl-md');
            var title = head ? (head.textContent || '').replace(/\s+/g, ' ').trim() : '';
            var all = sec.querySelector('.ttl-wrap > a[href]');
            var ja = document.cookie.indexOf('googtrans=/ja/ja') !== -1;
            // 2.100.0: a 2026 video opened away from its show (a wrestler page, a search): the row is the show's card
            // from StarScope instead of videos from elsewhere (assets/scopeplayer.js)
            try {
              var scl = window.__tvScopeCardList ? window.__tvScopeCardList(cards.map(function(c) { return c.href; })) : null;
              if (scl && scl.cards && scl.cards.length) { cards = scl.cards; title = scl.title || title; all = scl.all ? { href: scl.all } : null; }
            } catch (e) {}

            var html = '<h2 tabindex="-1" style="display:flex !important; align-items:center; color:#ffffff !important; font-family:Arial,Helvetica,sans-serif !important; font-size:22px; line-height:1.2; margin:0 0 14px 0; font-weight:700 !important; outline:none !important; user-select:none !important;"><span style="display:block; flex:0 0 auto; width:8px; height:26px; background:#F4C242; margin-right:12px;"></span><span>' + esc(title) + '</span></h2>' +
              '<div class="tv-grid-row" style="display:flex; flex-direction:row; gap:24px; overflow-x:auto; scroll-behavior:smooth; padding:12px 10px; margin:0 -10px;">';
            cards.forEach(function(it) {
              var bgStyle = it.bg ? 'background-image:url(' + esc(it.bg) + ');' : '';
              html += '<a class="tv-card" tabindex="0" href="' + esc(it.href) + '" style="' + cardCss + '"><div style="' + imgCss + ' ' + bgStyle + '"></div><div style="' + titleCss + '">' + esc(it.title) + '</div></a>';
            });
            if (all && all.href) {
              html += '<a class="tv-card notranslate" tabindex="0" href="' + esc(all.href) + '" style="flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); box-sizing:border-box; border-radius:8px; background:#11171E; border:2px solid #2a323c; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:10px; text-decoration:none; cursor:pointer; color:#ffffff; font-family:Arial,Helvetica,sans-serif; font-size:24px; font-weight:bold; min-height:165px;"><span>' + (ja ? 'すべて見る' : 'View All') + '</span><span style="color:#F4C242; font-size:34px; line-height:1;">&#8594;</span></a>';
            }
            html += '</div>';

            var wrap = document.createElement('div');
            wrap.className = 'tv-related-row';
            wrap.style.cssText = 'margin-bottom:35px; padding:0 14px;';
            wrap.innerHTML = html;
            sec.classList.add('tv-related-done');
            sec.insertBefore(wrap, sec.firstChild);
            return true;
          }

          // The site's own "Related Videos" heading above the rows (2.75.0). The page-wide pass only looked at heading
          // tags with that exact text, and on some video pages (with The card row) this one slipped through. Any short
          // label near the rows that reads Related videos / content in English or Japanese is put away; the rows keep
          // their own headings.
          var REL_RE = /^(related\s+(videos?|contents?)|関連(動画|コンテンツ|作品)(一覧)?)$/i;
          function hideRelatedHeads() {
            var sec = document.querySelector('.box-related-content');
            if (!sec) return;
            var scope = (sec.parentElement && sec.parentElement.parentElement) || sec.parentElement || document.body;
            Array.prototype.forEach.call(scope.querySelectorAll('h1, h2, h3, h4, h5, h6, p, div, span, strong, b'), function(el) {
              if (el.closest('.tv-related-row') || el.children.length > 3 || el.style.display === 'none') return;
              var t = (el.textContent || '').replace(/\s+/g, ' ').trim();
              if (t.length < 30 && REL_RE.test(t)) el.style.setProperty('display', 'none', 'important');
            });
          }

          var started = Date.now();
          var timer = setInterval(function() {
            var secs = Array.from(document.querySelectorAll('.box-related-content')).filter(function(s) { return !s.classList.contains('tv-related-done'); });
            var elapsed = Date.now() - started;
            hideRelatedHeads();
            // The first carousel is reversed and re-initialised by another script within about 4 seconds; wait for it.
            if (!window.__tvReverseCarouselDone && elapsed < 4600) return;
            secs.forEach(function(s) { build(s); });
            if (elapsed > 12000) {
              clearInterval(timer);
              // the translator can redraw the label later: look again every 3 s while the page is in view
              setInterval(function() { if (!(window.__tvRest && window.__tvRest())) hideRelatedHeads(); }, 3000);
            }
          }, 500);
        })();
    """.trimIndent()

    // Video pages: the player's control bar under the picture. Same buttons, labels and actions as the full screen
    // bar (the app supplies them: AndroidHost.barIds / barLabels / barAction), in one compact row. Focus lives on
    // these buttons, not inside the player frame, so Left/Right can never wander off into the player's hidden controls.
    private val playerBarJs = """
        (function(){
          if (window.__tvPlayerBar) return;
          if (!/^\/(contents|set)\/[0-9]+/.test(location.pathname)) return;
          if (!window.AndroidHost || !AndroidHost.barIds) return;
          window.__tvPlayerBar = true;

          var ACCENT = '${BAR_ACCENT}', DARK = '${BAR_TEXT_ON_ACCENT}', RADIUS = '${BAR_RADIUS_DP}px';
          var ids = [];
          try { ids = JSON.parse(AndroidHost.barIds()); } catch (e) {}
          if (!ids.length) return;

          var st = document.createElement('style');
          st.textContent =
            '#tv-pbar{display:flex;align-items:center;gap:14px;box-sizing:border-box;height:52px;padding:0 14px;margin:0;background:#020305;position:absolute;z-index:3;border:none;border-radius:0 0 6px 6px;font-family:Arial,Helvetica,sans-serif;color:#ffffff;}' +
            '#tv-pbar .tv-pb-time{flex:0 0 auto;font-size:14px;white-space:nowrap;}' +
            '#tv-pbar .tv-pb-track{flex:1 1 0;min-width:60px;height:8px;border-radius:4px;background:#3b4656;position:relative;overflow:hidden;}' +
            '#tv-pbar .tv-pb-fill{position:absolute;left:0;top:0;bottom:0;width:0;background:' + ACCENT + ';}' +
            '#tv-pbar .tv-pb-btns{flex:0 0 auto;display:flex;gap:2px;align-items:center;}' +
            // Icon buttons (2.59.0): no box; the icon is white, gold when focused, grey when not available.
            '#tv-pbar button.tv-pbtn{margin:0;padding:0;width:44px;height:44px;display:flex;align-items:center;justify-content:center;line-height:0;border-radius:0;background:none !important;border:0 !important;box-shadow:none !important;outline:none !important;color:#ffffff;cursor:pointer;}' +
            '#tv-pbar button.tv-pbtn.tv-off{color:#5A6472;}' +
            '#tv-pbar button.tv-pbtn:focus{color:#F4C242;}' +
            '#tv-pbar button.tv-pbtn[data-id="mute"]{margin-left:14px;}' +
            '#tv-pbar .tv-tel-s{fill:#F4C242;}' +
            '#tv-pskip{position:fixed;z-index:2147483000;display:none;flex-direction:column;gap:4px;padding:10px;border-radius:12px;background:rgba(0,0,0,0.88);border:2px solid rgba(255,255,255,0.25);font:700 15px Arial,Helvetica,sans-serif;color:#c9d2dc;}' +
            '#tv-pskip div{padding:5px 14px;border-radius:8px;white-space:nowrap;text-align:center;}' +
            '#tv-pskip div.on{background:' + ACCENT + ';color:' + DARK + ';}' +
            '.tv-nb, .tv-nb:focus{border:0 !important;box-shadow:none !important;outline:0 !important;}';
          (document.head || document.documentElement).appendChild(st);

          function playerFrame() { return document.querySelector('iframe[src*="vimeo.com"], iframe[src*="player"]'); }
          function menuOpen() { return document.documentElement.classList.contains('tv-sm-open'); }

          var bar = null, spacer = null, timeEl = null, fillEl = null, btns = {}, lastId = 'play';

          var buildTries = 0;
          function build() {
            var f = playerFrame();
            if (!f || !f.parentElement) return false;
            // The bar goes right above the related-videos section: the player's own wrapper can clip anything
            // placed inside it (it is a fixed-ratio box), which cut the bar off. Wait briefly for the section.
            var sec = document.querySelector('.box-related-content');
            if (!sec && ++buildTries < 8) return false;
            f.setAttribute('tabindex', '-1');   // the frame itself is never a keyboard stop
            f.style.background = '#020305';     // any edge the picture leaves inside the frame is black, like the bar
            // No thin outlines around the player or its wrappers.
            var n = f, depth = 0;
            while (n && n !== document.body && depth < 6) { n.classList.add('tv-nb'); n = n.parentElement; depth++; }
            bar = document.createElement('div');
            bar.id = 'tv-pbar';
            var html = '<span class="tv-pb-time">0:00 / 0:00</span><span class="tv-pb-track"><span class="tv-pb-fill"></span></span><span class="tv-pb-btns">';
            ids.forEach(function(id) { html += '<button type="button" class="tv-pbtn notranslate" translate="no" data-id="' + id + '"></button>'; });
            bar.innerHTML = html + '</span>';
            // The page keeps a bar-sized space where the bar used to go; the bar itself sits on the page body, placed
            // exactly under the picture (2.59.11). Inside the site's boxes its top was cut off by one of them.
            spacer = document.createElement('div');
            spacer.id = 'tv-pbar-sp';
            spacer.style.cssText = 'height:52px;margin:0 0 14px 0;';
            if (sec && sec.parentElement) sec.parentElement.insertBefore(spacer, sec);
            else f.parentElement.insertAdjacentElement('afterend', spacer);
            document.body.appendChild(bar);
            timeEl = bar.querySelector('.tv-pb-time');
            fillEl = bar.querySelector('.tv-pb-fill');
            Array.prototype.forEach.call(bar.querySelectorAll('button.tv-pbtn'), function(b) {
              btns[b.getAttribute('data-id')] = b;
              if (b.getAttribute('data-id') === 'index') {
                // Star Watcher: the telescope stands in for a word on this button.
                b.setAttribute('aria-label', 'Index this match');
                b.innerHTML = '<svg width="30" height="30" viewBox="0 -13 60 60" aria-hidden="true"><g transform="rotate(-32 24 20)"><rect x="9" y="15" width="24" height="10" rx="1.5" fill="currentColor"/><rect x="3" y="17.5" width="6" height="5" rx="1" fill="currentColor"/><path d="M33 12.5H40V27.5H33Z" fill="currentColor"/><ellipse cx="40" cy="20" rx="4.5" ry="8.5" fill="#0B1118" stroke="currentColor" stroke-width="1.4"/></g><path class="tv-tel-s" d="M50.5 -13Q50.5 -4.5 59 -4.5Q50.5 -4.5 50.5 4Q50.5 -4.5 42 -4.5Q50.5 -4.5 50.5 -13Z"/><path d="M23 25L14 45M25 25L34 45M24 25V44" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" fill="none"/></svg>';
              }
              b.addEventListener('focus', function() { lastId = b.getAttribute('data-id'); });
              b.addEventListener('click', function(e) { e.preventDefault(); act(b.getAttribute('data-id')); });
            });
            fit();
            refresh();
            return true;
          }

          // The bar is exactly as wide as, and lined up with, the picture above it.
          function fit() {
            var f = playerFrame();
            if (!bar || !f) return;
            var r = f.getBoundingClientRect();
            if (r.width < 50) return;
            bar.style.width = Math.round(r.width) + 'px';
            // Where the picture ends: the frame's bottom, or higher when the player letterboxes the video inside a
            // taller frame (its own black band under the picture would otherwise show as a gap above the bar).
            var bottom = r.bottom, vw = f.__tvVW || 0, vh = f.__tvVH || 0;
            if (vw > 0 && vh > 0) { var ph = r.width * vh / vw; if (ph < r.height - 1) bottom = r.top + (r.height + ph) / 2; }
            else if (f.__tvPlayer && !f.__tvAsk) {
              f.__tvAsk = true;
              try { Promise.all([f.__tvPlayer.getVideoWidth(), f.__tvPlayer.getVideoHeight()]).then(function(d) { f.__tvVW = d[0]; f.__tvVH = d[1]; }).catch(function() {}); } catch (e) {}
            }
            // The player's wrapper on the site is shorter than the frame and cuts its bottom off. Let the whole picture
            // show (2.59.8): any box around the frame that would hide part of it stops hiding. If one still does, the
            // bar lines up with where the picture is cut (2.59.7) rather than sitting under the hidden part.
            for (var a = f.parentElement, k = 0; a && a !== document.body && k < 8; a = a.parentElement, k++) {
              var cs = getComputedStyle(a);
              if (cs.overflow === 'visible' && cs.overflowY === 'visible') continue;
              var ab = a.getBoundingClientRect().bottom;
              if (ab >= bottom - 1) continue;
              a.style.setProperty('overflow', 'visible', 'important');
              cs = getComputedStyle(a);
              if (cs.overflow !== 'visible' || cs.overflowY !== 'visible') bottom = ab;
            }
            // The bar: on the page body, right under the picture, as wide as it.
            var sx = window.pageXOffset || 0, sy = window.pageYOffset || 0;
            bar.style.left = Math.round(r.left + sx) + 'px';
            bar.style.top = Math.round(bottom + sy) + 'px';
            // The space it leaves in the page starts where the bar does, so the rows below move with it.
            if (spacer) {
              spacer.style.marginTop = '0px';
              var top0 = spacer.getBoundingClientRect().top, gap = top0 - bottom;
              spacer.style.marginTop = (Math.abs(gap) > 1 ? -Math.round(gap) : 0) + 'px';
            }
          }

          function fmt(sec) {
            sec = Math.max(0, Math.floor(sec || 0));
            var h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
            return (h > 0 ? h + ':' + (m < 10 ? '0' : '') + m : m) + ':' + (s < 10 ? '0' : '') + s;
          }

          function refresh() {
            if (!bar) return;
            try { if (window.__tvRefreshStatus) window.__tvRefreshStatus(); } catch (e) {}
            var json = window.__tvStatusJson || '';
            var labels = {};
            try { labels = JSON.parse(AndroidHost.barLabels(json)); } catch (e) {}
            var icons = {};
            try { icons = JSON.parse(AndroidHost.barIcons(json)); } catch (e) {}
            ids.forEach(function(id) {
              var b = btns[id], ic = icons[id];
              if (labels[id] && b.getAttribute('aria-label') !== labels[id]) b.setAttribute('aria-label', labels[id]);
              if (!ic || !window.__tvBarSvg) return;
              var key = ic.k + '|' + ic.t + '|' + ic.on;
              if (b.__tvIcon !== key) { b.__tvIcon = key; b.innerHTML = window.__tvBarSvg(ic, 28); }
              b.classList.toggle('tv-off', !!ic.off);
            });
            if (json) {
              try {
                var j = JSON.parse(json);
                timeEl.textContent = fmt(j.t) + ' / ' + fmt(j.d);
                fillEl.style.width = (j.d > 0 ? Math.min(100, j.t / j.d * 100) : 0) + '%';
              } catch (e) {}
            }
          }

          var skipBox = null, skipTimer = 0;
          function showSkip(info, anchor) {
            if (!skipBox) { skipBox = document.createElement('div'); skipBox.id = 'tv-pskip'; document.body.appendChild(skipBox); }
            skipBox.innerHTML = '';
            // Largest at the top, so Up = bigger and Down = smaller, as on the remote.
            for (var i = info.sizes.length - 1; i >= 0; i--) {
              var d = document.createElement('div');
              d.textContent = info.sizes[i];
              if (i === info.idx) d.className = 'on';
              skipBox.appendChild(d);
            }
            skipBox.style.display = 'flex';
            var r = anchor.getBoundingClientRect();
            var h = skipBox.offsetHeight, w = skipBox.offsetWidth;
            skipBox.style.left = Math.max(8, Math.round(r.left + r.width / 2 - w / 2)) + 'px';
            skipBox.style.top = Math.max(8, Math.round(r.top - h - 10)) + 'px';
            clearTimeout(skipTimer);
            skipTimer = setTimeout(function() { if (skipBox) skipBox.style.display = 'none'; }, 2500);
          }

          // Up / Down on the StarScope bell (2.65.0): the same pop-up, listing the entrance modes, top to bottom.
          function showBell(info, anchor) {
            showSkip({ sizes: info.modes.slice().reverse(), idx: info.modes.length - 1 - info.idx }, anchor);
          }

          function act(id) {
            try { AndroidHost.barAction(id); } catch (e) {}
            setTimeout(refresh, 300);
          }

          window.__tvFocusBar = function(id) {
            // The set order card keeps focus until a key is pressed (assets/setcard.js).
            if (window.__tvSetCardHold && window.__tvSetCardHold()) return true;
            var b = btns[id || lastId] || btns[ids[0]];
            if (!b) return false;
            try { b.focus({ preventScroll: true }); } catch (e) { b.focus(); }
            // Title, picture and bar all fit on screen together, so show the page from the top.
            try { window.scrollTo({ top: 0, left: 0, behavior: 'smooth' }); } catch (e) { window.scrollTo(0, 0); }
            return true;
          };

          // First visible video link below the bar: the related row on a video page, a set's row, or the grid.
          function firstCard() {
            var barBottom = bar ? bar.getBoundingClientRect().bottom : 0;
            var sels = ['.tv-related-row a.tv-card', 'a.tv-card', 'a.tv-thumbnail-link', '.content-list-item a[href]', 'a[href*="/contents/"]'];
            for (var s = 0; s < sels.length; s++) {
              var l = document.querySelectorAll(sels[s]);
              for (var i = 0; i < l.length; i++) {
                var q = l[i].getBoundingClientRect();
                if (q.width > 0 && q.height > 0 && q.top >= barBottom - 5 && !l[i].closest('#tv-pbar')) return l[i];
              }
            }
            return null;
          }

          // Keyboard focus can end up nowhere (on the page itself) after leaving full screen, and then the
          // arrow keys only scroll. This puts it back on the bar, or on the first related video for Down.
          window.__tvRecoverFocus = function(toCard) {
            var ae = document.activeElement;
            // Lost = nowhere, or on something that is not a button/link/field (a plain DIV can grab focus on set pages).
            var lost = !ae || ae === document.body || ae === document.documentElement || !document.contains(ae) ||
              !(ae.matches && ae.matches('a, button, input, select, textarea, [role="button"]'));
            if (!lost) return false;
            if (toCard) {
              var c = firstCard();
              if (c) {
                try { c.focus({ preventScroll: true }); } catch (x) { c.focus(); }
                try { c.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {}
                return true;
              }
            }
            return window.__tvFocusBar();
          };
          window.addEventListener('keydown', function(e) {
            var k = e.keyCode;
            if (k < 37 || k > 40 || menuOpen()) return;
            if (window.__tvRecoverFocus(k === 40)) { e.preventDefault(); e.stopPropagation(); }
          }, true);

          document.addEventListener('keydown', function(e) {
            if (menuOpen()) return;
            var ae = document.activeElement;
            if (!ae || !ae.classList || !ae.classList.contains('tv-pbtn')) return;
            var k = e.keyCode;
            var i = ids.indexOf(ae.getAttribute('data-id'));
            var did = ae.getAttribute('data-id');
            if ((k === 38 || k === 40) && (did === 'back' || did === 'fwd') && AndroidHost.skipStep) {
              // Up / Down on -/+: choose the skip size (Up = bigger, Down = smaller); OK skips by it.
              e.preventDefault(); e.stopPropagation();
              var info = null;
              try { info = JSON.parse(AndroidHost.skipStep(k === 38 ? 1 : -1)); } catch (x) {}
              refresh();
              if (info) showSkip(info, ae);
              return;
            }
            if ((k === 38 || k === 40) && did === 'bell' && AndroidHost.bellStep) {
              // Up / Down on the bell: Off, Skip entrances, Bell to bell (Up = towards Off).
              e.preventDefault(); e.stopPropagation();
              var bi = null;
              try { bi = JSON.parse(AndroidHost.bellStep(k === 38 ? -1 : 1)); } catch (x) {}
              refresh();
              if (bi) showBell(bi, ae);
              return;
            }
            if (k === 39) {                       // Right: next button, stops at the last
              e.preventDefault(); e.stopPropagation();
              if (i < ids.length - 1) btns[ids[i + 1]].focus();
            } else if (k === 37) {                // Left: previous button; before the first, the menu
              e.preventDefault(); e.stopPropagation();
              if (i > 0) btns[ids[i - 1]].focus();
              else if (window.__tvOpenMenu) window.__tvOpenMenu();
            } else if (k === 38) {                // Up: nothing above the bar
              e.preventDefault(); e.stopPropagation();
            } else if (k === 40) {                // Down: on to the first related video
              var c = firstCard();
              if (c) {
                e.preventDefault(); e.stopPropagation();
                try { c.focus({ preventScroll: true }); } catch (x) { c.focus(); }
                try { c.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {}
              }
            } else if (k === 13 || k === 23) {
              e.preventDefault(); e.stopPropagation();
              act(ae.getAttribute('data-id'));
            }
          }, true);

          var tries = 0, focused = false;
          var timer = setInterval(function() {
            tries++;
            if (!bar) { build(); }
            else {
              fit();
              if (!focused) {
                focused = true;
                var ae = document.activeElement;
                if (!ae || ae === document.body || ae.tagName === 'IFRAME') window.__tvFocusBar('play');
              }
            }
            if (tries > 120) clearInterval(timer);
          }, 500);
          // Keep the bar against the picture even when the page shifts later (fit only moves it when there is a gap).
          setInterval(function() { if (bar && !document.hidden) { fit(); refresh(); } }, 500);
          window.addEventListener('resize', fit);
        })();
    """.trimIndent()

    // Eras page: reached from Years > Era Test (a search page address carrying "tvera=<n>"). Everything on it comes
    // from the app's eras.json and factions.json plus the pictures a private build has. Nothing is requested when
    // it opens; each tile is a link that runs one search (names or show, plus the year) when it is chosen.
    private val eraJs = """
(function(){
  if (window.__tvEra) return;
  var mm = /[?&]tvera=([0-9]+)/.exec(location.search);
  if (!mm || location.pathname.indexOf('/contents/search') !== 0) return;
  if (!window.AndroidHost || !AndroidHost.erasJson) return;
  var data = null;
  try { data = JSON.parse(AndroidHost.erasJson()); } catch (e) {}
  if (!data || !data.eras) return;
  var facs = {};
  try { ((JSON.parse(AndroidHost.factionsJson()).factions) || []).forEach(function(f) { facs[f.id] = f; }); } catch (e) {}
  window.__tvEra = true;
  window.__tvInfiniteScroll = true;
  var cur = parseInt(mm[1], 10) || 1;
  // Link checks from the daily file (Muse): how many videos each search found. A search known to be empty is not
  // linked: it falls back to a page that has videos, or is greyed out. Nothing here makes a request.
  var counts = {};
  try { counts = (AndroidHost.erasChecks && JSON.parse(AndroidHost.erasChecks() || '{}')) || {}; } catch (e) { counts = {}; }
  var info = {};
  try { info = (AndroidHost.erasInfo && JSON.parse(AndroidHost.erasInfo() || '{}')) || {}; } catch (e) { info = {}; }
  // "12 videos · 2016–2018" for a checked search (blank when the daily file has nothing for it).
  function seen(words, year) {
    var k = kwOf(words, year), n = counts[k], i = info[k] || {}, out = [];
    if (typeof n !== 'number' || n < 1) return '';
    out.push(n + (i.full ? '+' : '') + ' ' + T('videos', '本'));
    var a = String(i.oldest || '').slice(0, 4), b = String(i.newest || '').slice(0, 4);
    if (a && b) out.push(a === b ? a : a + '\u2013' + b);
    return out.join(' \u00b7 ');
  }
  function kwOf(words, year) { return (String(words || '') + (year ? ' ' + year + '/' : '')).trim(); }
  function isEmpty(words, year, dead) { return dead === true || counts[kwOf(words, year)] === 0; }
  // A search with no videos is never dropped: it is widened. Wrestler: first word of the name. Show: the same words
  // without the year; if that is empty too, the year page. Each step is only taken when the daily file says 0.
  function widen(words, year, dead, kind) {
    if (!isEmpty(words, year, dead)) return { url: searchUrl(words, year), step: 0 };
    if (kind === 'wrestler') { var f1 = String(words).split(' ')[0]; return { url: searchUrl(f1, ''), step: 1 }; }
    if (kind === 'show' && year) {
      if (!isEmpty(words, '', false)) return { url: searchUrl(words, ''), step: 1 };
      return { url: '/contents/category/' + (year === '2020' ? '_2020' : year), step: 2 };
    }
    return { url: searchUrl(words, year), step: 0 };
  }
  var notice = '';

  function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
  function T(en, ja) { return isJa() ? ja : en; }
  function esc(t) { return String(t == null ? '' : t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }
  function menuOpen() { return document.documentElement.classList.contains('tv-sm-open'); }
  function searchUrl(words, year) {
    var w = String(words || '') + (year ? ' ' + year + '/' : '');
    return '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(w.trim()) + '&activetab=contents&page=1';
  }
  function eraOf(n) { var r = null; data.eras.forEach(function(e) { if (e.n === n) r = e; }); return r; }

  var st = document.createElement('style');
  st.textContent = [
    '#tv-era{position:fixed;left:0;top:0;right:0;bottom:0;z-index:99000;background:#0B1118;color:#ffffff;font-family:Arial,Helvetica,sans-serif;display:flex;flex-direction:column;}',
    '#tv-era, #tv-era *{word-break:normal !important;overflow-wrap:normal !important;hyphens:none !important;box-sizing:border-box;}',
    '#tv-era-scroll{flex:1 1 auto;min-height:0;overflow-y:auto;padding:20px 24px 60px 24px;scrollbar-width:none;display:flex;flex-direction:column;gap:12px;}',
    '#tv-era-scroll::-webkit-scrollbar{display:none;}',
    '#tv-era a{color:inherit;text-decoration:none !important;outline:none !important;}',
    '#tv-era .tv-eh{display:flex;align-items:center;gap:14px;}',
    '#tv-era .tv-eh-bar{width:10px;height:36px;background:#F4C242;border-radius:4px;flex:0 0 auto;}',
    '#tv-era .tv-eh-t{font-size:30px;font-weight:900;}',
    '#tv-era .tv-eh-i{margin-left:auto;text-align:right;font-size:15px;font-weight:600;color:#9AA6B4;}',
    '#tv-era .tv-ech{display:flex;gap:10px;}',
    '#tv-era .tv-bands{display:flex;flex-direction:column;gap:10px;}',
    '#tv-era .tv-band{display:flex;align-items:stretch;gap:18px;background:#121922;border:2px solid #2A323C;border-radius:12px;padding:12px 14px;}',
    '#tv-era .tv-bh{flex:0 0 330px;display:flex;gap:14px;align-items:center;}',
    '#tv-era .tv-bk{width:64px;height:64px;flex:0 0 auto;background:#0F151C;border:2px solid #2A323C;border-radius:12px;display:flex;align-items:center;justify-content:center;font-size:30px;font-weight:900;color:#F4C242;line-height:1;}',
    '#tv-era .tv-by{flex:1 1 0;min-width:0;display:flex;gap:8px;align-items:stretch;}',
    '#tv-era .tv-yt{flex:0 0 108px;min-width:0;display:flex;flex-direction:column;justify-content:center;background:#161F2A;border:3px solid #2A323C;border-radius:8px;padding:6px 10px;}',
    '#tv-era .tv-yt:focus{background:#172029;border-color:#F4C242;}',
    '#tv-era .tv-yt .y{font-size:22px;font-weight:900;}',
    '#tv-era .tv-yt .s,#tv-era .tv-yt .a{display:block;font-size:12px;font-weight:600;color:#9AA6B4;margin-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
    '#tv-era .tv-yt.tv-yo{margin-left:auto;flex:0 0 150px;}',
    '#tv-era .tv-yt.tv-yo .a{font-size:15px;font-weight:800;color:#F4C242;margin-top:0;}',
    '#tv-era .tv-chip{flex:1 1 0;min-width:0;display:flex;align-items:center;gap:12px;height:52px;padding:0 14px;border-radius:20px;border:3px solid #2A323C;background:#161F2A;color:#C9D2DC;}',
    '#tv-era .tv-chip.tv-on{background:#FFB347;border-color:#FFB347;color:#1A1A1A;}',
    '#tv-era .tv-chip:focus{border-color:#F4C242;}',
    '#tv-era .tv-chip .k{font-size:24px;font-weight:900;line-height:1;}',
    '#tv-era .tv-chip .n{font-size:14px;font-weight:700;line-height:1.15;}',
    '#tv-era .tv-chip .y{font-size:12px;font-weight:600;opacity:.85;margin-top:2px;}',
    '#tv-era .tv-tlw{position:relative;height:58px;margin:0 6px;flex:0 0 auto;}',
    '#tv-era .tv-yc{position:absolute;top:14px;transform:translateX(-50%);padding:2px 10px;font-size:13px;}',
    '#tv-era .tv-seg{position:absolute;top:0;height:8px;border-radius:4px;background:#3B4656;}',
    '#tv-era .tv-seg.tv-on{background:#F4C242;}',
    '#tv-era .tv-tk{position:absolute;top:0;width:2px;height:14px;background:#9AA6B4;}',
    '#tv-era .tv-tl{position:absolute;top:18px;font-size:14px;font-weight:700;color:#9AA6B4;transform:translateX(-50%);white-space:nowrap;}',
    '#tv-era .tv-desc{display:flex;gap:18px;align-items:center;background:#121922;border:2px solid #2A323C;border-radius:14px;padding:12px 18px;}',
    '#tv-era .tv-emb{width:84px;height:84px;flex:0 0 auto;background:#0F151C;border:2px solid #2A323C;border-radius:12px;display:flex;align-items:center;justify-content:center;position:relative;}',
    '#tv-era .tv-emb-k{position:absolute;right:-8px;bottom:-8px;width:28px;height:28px;border-radius:6px;background:#F4C242;color:#1A1A1A;font-size:18px;font-weight:900;display:flex;align-items:center;justify-content:center;}',
    '#tv-era .tv-lbl{font-size:15px;font-weight:800;letter-spacing:.14em;color:#F4C242;text-transform:uppercase;}',
    '#tv-era .tv-sech{display:flex;align-items:center;gap:10px;margin-bottom:8px;}',
    '#tv-era .tv-sec{margin-top:16px;}',
    '#tv-era .tv-sech i{width:8px;height:26px;background:#F4C242;border-radius:4px;flex:0 0 auto;}',
    '#tv-era .tv-hint{font-size:13px;font-weight:600;color:#9AA6B4;}',
        '#tv-era .tv-pill{display:inline-block;border-radius:20px;border:3px solid #2A323C;background:#0F151C;padding:4px 12px;font-size:13px;font-weight:700;color:#C9D2DC;}',
    '#tv-era a.tv-pill:focus{border-color:#F4C242;background:#172029;color:#fff;}',
    '#tv-era .tv-pillr{display:inline-block;border-radius:20px;border:2px solid #2A323C;background:#0F151C;padding:4px 12px;font-size:13px;font-weight:700;color:#C9D2DC;}',
    '#tv-era .tv-rg{display:flex;gap:16px;}',
    '#tv-era .tv-rc{flex:1 1 0;min-width:0;background:#161F2A;border:3px solid #2A323C;border-radius:12px;padding:8px 8px 10px 8px;}',
    '#tv-era .tv-card{display:block;background:#0F151C;border:3px solid transparent;border-radius:10px;padding:12px 14px;}',
    '#tv-era .tv-card:focus{background:#172029;border-color:#F4C242;outline:none !important;box-shadow:none !important;transform:none !important;}',
    '#tv-era .tv-card .tv-rrow{display:flex;flex-direction:column;align-items:flex-start;gap:10px;margin:0;}',
    '#tv-era .tv-belt{flex:0 0 auto;width:106px;height:57px;display:flex;align-items:center;justify-content:center;overflow:hidden;}',
    '#tv-era .tv-belt img{max-width:100%;max-height:100%;object-fit:contain;}',
    '#tv-era .tv-1{font-size:17px;font-weight:700;line-height:1.15;}',
    '#tv-era .tv-1 s{text-decoration:none;color:#9AA6B4;font-weight:600;font-size:15px;}',
    '#tv-era .tv-2{font-size:14px;font-weight:600;color:#C9D2DC;margin-top:2px;}',
    '#tv-era .tv-3{font-size:13px;font-weight:700;color:#F4C242;margin-top:2px;}',
    '#tv-era .tv-oth{display:flex;flex-wrap:wrap;gap:6px;margin:8px 0 0 4px;}',
    '#tv-era .tv-vc{flex:1 1 0;min-width:0;display:block;background:#1a1a1a;border:3px solid transparent;border-radius:8px;overflow:hidden;position:relative;}',
    '#tv-era .tv-vc:focus{border-color:#F4C242;}',
    '#tv-era .tv-th{height:64px;background:linear-gradient(135deg,#172029,#0F151C 70%);display:flex;align-items:center;justify-content:center;gap:12px;}',
    '#tv-era .tv-th b{font-size:16px;font-weight:900;color:#fff;text-align:center;line-height:1.1;letter-spacing:.02em;}',
    '#tv-era .tv-th em{font-style:normal;font-size:13px;font-weight:800;color:#F4C242;}',
    '#tv-era .tv-tg{position:absolute;top:8px;left:8px;background:#FFB347;color:#1A1A1A;border-radius:4px;padding:2px 7px;font-size:12px;font-weight:800;letter-spacing:.06em;}',
    '#tv-era .tv-dt{position:absolute;top:8px;right:8px;background:#F4C242;color:#1A1A1A;border-radius:4px;padding:2px 7px;font-size:12px;font-weight:800;}',
    '#tv-era .tv-vt{padding:8px 12px 2px 12px;font-size:14px;font-weight:700;line-height:1.25;}',
    '#tv-era .tv-vh{padding:0 12px 10px 12px;font-size:11px;font-weight:600;color:#9AA6B4;}',
    '#tv-era .tv-cols{display:flex;gap:18px;}',
    '#tv-era .tv-col{min-width:0;}',
    '#tv-era .tv-g4{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:8px;}',
    '#tv-era .tv-tile{display:block;background:#161F2A;border:3px solid #2A323C;border-radius:8px;padding:8px 11px;}',
    '#tv-era .tv-tile:focus{background:#172029;border-color:#F4C242;}',
    '#tv-era .tv-tile .a{font-size:15px;font-weight:700;color:#fff;}',
    '#tv-era .tv-tile .b{font-size:12px;font-weight:600;color:#9AA6B4;margin-top:2px;}',
    '#tv-era .tv-fac{display:flex;gap:12px;align-items:center;margin-bottom:8px;}',
    '#tv-era .tv-fac .nm{font-size:17px;font-weight:700;}',
    '#tv-era .tv-fmark{width:46px;height:46px;flex:0 0 auto;border-radius:8px;border:2px dashed #3B4656;background:#0F151C;display:flex;align-items:center;justify-content:center;font-size:15px;font-weight:900;color:#F4C242;overflow:hidden;}',
    '#tv-era .tv-fmark.tv-pic{width:76px;height:54px;border:0;border-radius:0;background:none;padding:0;}',
    '#tv-era .tv-fmark img{max-width:100%;max-height:100%;object-fit:contain;}',
    '#tv-era .tv-show{display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;padding:10px 14px;}',
    '#tv-era .tv-off{opacity:.45;}',
    '#tv-era .tv-show .w{font-size:13px;font-weight:800;color:#F4C242;white-space:nowrap;margin-left:10px;}'
  ].join('\n');
  (document.head || document.documentElement).appendChild(st);

  var root = document.createElement('div');
  root.id = 'tv-era';
  root.innerHTML = '<div id="tv-era-scroll"></div>';
  (document.body || document.documentElement).appendChild(root);
  var scroller = root.firstChild;

  var BEL = '<svg width="104" height="52" viewBox="0 0 120 60" fill="none" stroke="#F4C242" stroke-width="2.4" stroke-linejoin="round" aria-hidden="true"><rect x="4" y="20" width="112" height="20" rx="5" fill="FILL"></rect><circle cx="60" cy="30" r="21" fill="#161F2A"></circle><circle cx="60" cy="30" r="12"></circle><rect x="14" y="24" width="14" height="12" rx="2"></rect><rect x="92" y="24" width="14" height="12" rx="2"></rect></svg>';
  var EMB = {
    2: '<svg width="92" height="92" viewBox="0 0 120 120" fill="none" stroke="#F4C242" stroke-width="3" aria-hidden="true"><circle cx="60" cy="40" r="26"></circle><circle cx="41" cy="74" r="26"></circle><circle cx="79" cy="74" r="26"></circle></svg>',
    1: '<svg width="92" height="92" viewBox="0 0 120 120" fill="none" stroke="#F4C242" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="60" cy="64" r="20"></circle><path d="M60 24v10M26 64h10M84 64h10M36 40l7 7M84 40l-7 7"></path><path d="M20 98h80"></path></svg>',
    3: '<svg width="92" height="92" viewBox="0 0 120 120" fill="none" stroke="#F4C242" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="22" y="22" width="30" height="30" rx="4"></rect><rect x="68" y="22" width="30" height="30" rx="4"></rect><rect x="22" y="68" width="30" height="30" rx="4"></rect><rect x="68" y="68" width="30" height="30" rx="4"></rect><path d="M52 37h16M52 83h16M37 52v16M83 52v16"></path></svg>',
    4: '<svg width="92" height="92" viewBox="0 0 120 120" fill="none" stroke="#F4C242" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><ellipse cx="60" cy="60" rx="46" ry="30"></ellipse><ellipse cx="60" cy="60" rx="26" ry="15"></ellipse><path d="M14 60h20M86 60h20M60 30v15M60 75v15"></path></svg>',
    5: '<svg width="92" height="92" viewBox="0 0 120 120" fill="none" stroke="#F4C242" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M30 78a30 30 0 0 1 60 0"></path><path d="M16 78h88M60 28v12M28 42l8 8M92 42l-8 8M34 92h52"></path></svg>'
  };
  var BOUNDS = [[0, 26.2, 1], [26.6, 20.4, 2], [47.4, 7.8, 3], [55.6, 27.4, 4], [83.4, 16.6, 5]].map(function(b) { return [Math.round((100 - b[0] - b[1]) * 10) / 10, b[1], b[2]]; });   // newest on the left, like the champions lineage
  var ALL = mm[1] === '0';

  function sec(title, hint, body) {
    return '<div class="tv-sec"><div class="tv-sech"><i></i><div class="tv-lbl">' + esc(title) + '</div>' + (hint ? '<div class="tv-hint">' + esc(hint) + '</div>' : '') + '</div>' + body + '</div>';
  }
  function tile(name, note, url) {
    return '<a class="tv-tile" tabindex="0" href="' + esc(url) + '"><div class="a">' + esc(name) + '</div><div class="b">' + esc(note || '') + '</div></a>';
  }
  function wr(list) {
    return '<div class="tv-g4">' + list.map(function(w) {
      return tile(w.name, w.note, widen(w.search || w.name, '', w.dead, 'wrestler').url);
    }).join('') + '</div>';
  }

  function renderAll() {
    var yearShow = {};
    data.eras.forEach(function(x) { (x.shows || []).forEach(function(s) { if (s.year && !yearShow[s.year] && !s.dead) yearShow[s.year] = s.name; }); });
    var h = '<div class="tv-eh"><div class="tv-eh-bar"></div><div class="tv-eh-t">' + esc(T('All Years & Eras', 'すべての年と時代')) + '</div><div class="tv-eh-i">' + esc(T('Up and Down change era. Left and Right move along its years. OK opens the page.', '上下で時代、左右で年を選択。OKで開きます。')) + '</div></div>';
    h += '<div class="tv-bands">' + data.eras.slice().reverse().map(function(x) {
      var ys = (x.yearChips || []).slice().reverse().map(function(y) {
        return '<a class="tv-yt" tabindex="0" href="' + (window.__tvYearUrl ? window.__tvYearUrl(y) : '/contents/category/' + (y === '2020' ? '_2020' : y)) + '"><span class="y">' + esc(y) + '</span><span class="s">' + esc(yearShow[y] || T('Year page', '年別ページ')) + '</span></a>';
      }).join('');
      var path = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(x.seed || 'Stardom') + '&activetab=contents&page=1&tvera=' + x.n;
      return '<div class="tv-band"><div class="tv-bh"><div class="tv-bk notranslate" translate="no">' + esc(x.kanji) + '</div><div style="min-width:0"><div class="tv-lbl" style="font-size:12px">' + esc(T('ERA ' + x.n + ' OF 5', '時代 ' + x.n + ' / 5')) + '</div><div style="font-size:21px;font-weight:900;line-height:1.1;margin-top:2px">' + esc(x.name) + '</div><div style="font-size:13px;font-weight:700;color:#C9D2DC;margin-top:3px">' + esc(x.years) + '</div></div></div>' +
        '<div class="tv-by">' + ys + '<a class="tv-yt tv-yo" tabindex="0" href="' + esc(path) + '"><span class="a">' + esc(T('Open era page', '時代ページ')) + '</span><span class="s">' + esc(T('Reigns, rivalries, shows', '王座・因縁・大会')) + '</span></a></div></div>';
    }).join('') + '</div>';
    scroller.innerHTML = h;
  }

  function render() {
    if (ALL) { renderAll(); return; }
    var e = eraOf(cur) || eraOf(1);
    var h = '';
    h += '<div class="tv-eh"><div class="tv-eh-bar"></div><div class="tv-eh-t">' + esc(T('Eras', '時代')) + '</div><div class="tv-eh-i">' + esc(notice || T('Left and Right choose an era. OK opens a tile and runs one search.', '左右で時代を選択。OKでタイルを開くと検索します。')) + '</div></div>';
    h += '<div class="tv-ech">' + data.eras.slice().reverse().map(function(x) {
      return '<a class="tv-chip' + (x.n === cur ? ' tv-on' : '') + '" tabindex="0" data-era="' + x.n + '"><b class="k notranslate" translate="no">' + esc(x.kanji) + '</b><div><div class="n">' + esc(x.name) + '</div><div class="y">' + esc(x.years) + '</div></div></a>';
    }).join('') + '</div>';
    var yc = e.yearChips || [], act = null;
    BOUNDS.forEach(function(bb) { if (bb[2] === e.n) act = bb; });
    h += '<div class="tv-tlw">' + BOUNDS.map(function(bb) { return '<div class="tv-seg' + (bb[2] === e.n ? ' tv-on' : '') + '" style="left:' + bb[0] + '%;width:' + bb[1] + '%"></div>'; }).join('') +
      [[0, '2011', 0], [26.4, '2015', 1], [47.2, '2018', 1], [55.4, '2019', 0], [83.2, '2024', 0]].map(function(t) {
        var hide = yc.indexOf(t[1]) >= 0;   // this era's own year chips stand in for its two end labels
        var px = Math.round((100 - t[0]) * 10) / 10;
        return '<div class="tv-tk" style="left:' + px + '%;' + (t[2] ? 'background:#F4C242' : '') + '"></div>' + (hide ? '' : '<div class="tv-tl" style="' + (px > 99 ? 'right:0;transform:none;' : 'left:' + px + '%;') + (t[2] ? 'color:#F4C242' : '') + '">' + t[1] + '</div>');
      }).join('') + (e.n === 5 ? '' : '<div class="tv-tl" style="left:0;transform:none">' + esc(T('now', '現在')) + '</div>') +
      (act ? yc.slice().reverse().map(function(y, k) { return '<a class="tv-pill tv-yc" tabindex="0" style="left:' + (act[0] + act[1] * (k + 0.5) / yc.length) + '%" href="' + (window.__tvYearUrl ? window.__tvYearUrl(y) : '/contents/category/' + (y === '2020' ? '_2020' : y)) + '">' + y + '</a>'; }).join('') : '') + '</div>';
    if (!e.reigns) {
      h += '<div class="tv-desc"><div><div class="tv-lbl" style="font-size:13px">' + esc(T('Era ' + e.n + ' of 5', '時代 ' + e.n + ' / 5')) + '</div><div style="font-size:30px;font-weight:900;margin-top:4px">' + esc(e.name) + '</div><div style="font-size:17px;font-weight:700;color:#C9D2DC;margin-top:4px">' + esc(e.ja || '') + ' · ' + esc(e.years) + '</div><div style="font-size:15px;color:#9AA6B4;margin-top:8px">' + esc(T('This era is not built yet.', 'この時代はまだ準備中です。')) + '</div></div></div>';
      if (e.rising) h += sec(T('Rising stars', '新星'), '', wr(e.rising));
      scroller.innerHTML = h;
      return;
    }
    h += '<div class="tv-desc"><div class="tv-emb">' + (EMB[e.n] || '') + '<div class="tv-emb-k notranslate" translate="no">' + esc(e.kanji) + '</div></div><div style="flex:1 1 0;min-width:0">' +
      '<div class="tv-lbl" style="font-size:11px">' + esc(e.eyebrow || '') + '</div>' +
      '<div style="font-size:24px;font-weight:900;margin-top:2px">' + esc(e.title || e.name) + '</div>' +
      '<div style="font-size:14px;font-weight:700;color:#C9D2DC;margin-top:3px">' + esc(e.tagline || '') + '</div>' +
      '<div style="font-size:12px;font-weight:500;color:#C9D2DC;margin-top:4px;line-height:1.35">' + esc(e.blurb || '') + '</div>' +
      '</div></div>';
    // 2.109.0: an era with a "scope" block (assets/eranew.js). Reigns and factions come from the lineage and factions
    // files in every build; the numbers, thumbnails, posters and rivalry lists only once its years are all StarScope
    // complete years. Until then the parts below are drawn as before.
    var N = window.__tvEraNew, NS = !!(N && N.has(e)), SC = NS && N.scopeOn(e);
    if (NS) N.addCss();
    // title reigns
    var rg = NS ? N.reigns(e) : '<div class="tv-rg">' + (e.reigns || []).map(function(r) {
      var pic = ''; try { pic = AndroidHost.beltDataUri(r.beltId) || ''; } catch (x) {}
      var belt = pic ? '<img src="' + esc(pic) + '" alt="">' : BEL.replace('FILL', r.beltId === 'world' ? '#2A1C10' : '#2A323C');
      var base = '/mypage?tvch=' + esc(r.beltId) + '&tvrn=';
      return '<div class="tv-rc"><a class="tv-card" tabindex="0" href="' + base + r.rn + '"><div class="tv-rrow"><div class="tv-belt">' + belt + '</div><div><div class="tv-1 notranslate" translate="no">' + esc(r.title) + (r.belt ? ' <s>· ' + esc(r.belt) + '</s>' : '') + '</div><div class="tv-2">' + esc(r.holder) + '</div><div class="tv-3">' + esc(r.stat) + '</div></div></div></a>' +
        '<div class="tv-oth">' + (r.others || []).map(function(o) { return '<a class="tv-pill" tabindex="0" href="' + base + o.rn + '">' + esc(o.t) + '</a>'; }).join('') + '</div></div>';
    }).join('') + '</div>';
    h += sec(T('Dominant title reigns', '王座の長期政権'), '', rg);
    // rivalries
    var rv = '<div class="tv-rg">' + (e.rivalries || []).map(function(r) {
      var names = r.b ? '<b>' + esc(r.a).replace(' ', '<br>') + '</b><em>VS</em><b>' + esc(r.b).replace(' ', '<br>') + '</b>' : '<b>' + esc(r.a).toUpperCase() + '</b>';
      var emp = isEmpty(r.words, '', r.dead), href = emp ? searchUrl(r.a, '') : searchUrl(r.words, '');
      return '<a class="tv-vc" tabindex="0" href="' + esc(href) + '"><div class="tv-th">' + names + '</div><span class="tv-tg">' + esc(r.tag) + '</span><span class="tv-dt">' + esc(r.when) + '</span><div class="tv-vt">' + esc(r.title) + '</div><div class="tv-vh">' + esc(T('Search', '検索')) + ' · ' + esc(emp ? r.a : r.words) + (seen(emp ? r.a : r.words, '') ? ' · ' + esc(seen(emp ? r.a : r.words, '')) : '') + '</div></a>';
    }).join('') + '</div>';
    // top rated matches (shared rows from toprated.js; the last row opens the full list for this era)
    try {
      var tr = SC ? null : (window.__tvTopRows ? window.__tvTopRows(e.n, 5) : null);
      if (SC) { var tn = N.top(e); if (tn) h += sec(T('Top rated matches', '高評価の試合'), T('Fan voted ratings from Cagematch.net', 'Cagematch.netのファン投票'), tn); }
      if (tr) {
        var allRow = '<a class="tp-row tp-lk tp-all" tabindex="0" href="/mypage?tvtop=era&e=' + e.n + '"><div class="tp-mt"><div class="a">' + esc(T('All ' + tr.total + ' matches in this era', 'この時代の全' + tr.total + '試合')) + '</div></div></a>';
        h += sec(T('Top rated matches', '高評価の試合'), T('Fan voted ratings from Cagematch.net', 'Cagematch.netのファン投票'), tr.html.replace(/<\/div>$/, allRow + '</div>'));
      }
    } catch (x) {}
    if (SC) h += sec(T('Defining rivalries', '名勝負・因縁'), T('OK lists every StarScope match between them', 'OKで両者のStarScope全試合'), N.rivalries(e));
    else h += sec(T('Defining rivalries', '名勝負・因縁'), T('each tile runs one search: the two names and the year', '2人の名前と年で1回検索'), rv);
    if (SC) { var shn = N.shows(e); if (shn) h += sec(T('Must-see shows', '必見の大会'), '', shn); }
    // wrestlers / factions / shows
    var left = NS ? sec(T('Top wrestlers', 'トップ選手'), '', N.people(e.scope.wrestlers, e, false, SC)) + (SC ? '<div style="height:18px"></div>' + sec(T('Top tag teams', 'トップタッグチーム'), T('most matches together, 2 v 2', '2対2で組んだ試合数'), N.tagTeams(e, 4)) : '') + '<div style="height:18px"></div>' + sec(T('Rising stars', '新星'), '', N.people(e.scope.rising, e, true, SC))
      : sec(T('Top wrestlers', 'トップ選手'), '', wr(e.wrestlers || [])) + '<div style="height:18px"></div>' + sec(T('Rising stars', '新星'), '', wr(e.rising || []));
    var fc = (e.factions || []).map(function(x) {
      var f = facs[x.id], own = false;
      if (!f && x.name) { f = { id: x.id, name: x.name, search: x.search }; own = true; }
      if (!f) return '';
      var pic = ''; try { pic = AndroidHost.factionLogo(f.id) || ''; } catch (q) {}
      var path = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(f.home === false ? f.members[0].search : (f.search || f.name)) + (own ? '&activetab=contents&page=1' : '&tvfaction=' + encodeURIComponent(f.id)) + (window.AndroidHost && AndroidHost.categoriesOn && AndroidHost.categoriesOn() ? '&q%5Btype%5D=single' : '');
      var nm = String(f.name).replace(/ \(.*\)$/, '');
      return '<a class="tv-tile tv-fac" tabindex="0" href="' + esc(path) + '"><div class="tv-fmark' + (pic ? ' tv-pic' : '') + '">' + (pic ? '<img src="' + esc(pic) + '" alt="">' : esc(x.mono || nm.slice(0, 2))) + '</div><div><div class="nm">' + esc(nm) + '</div><div class="b" style="font-size:12px;font-weight:600;color:#9AA6B4;margin-top:2px">' + esc(x.sub || '') + '</div></div></a>';
    }).join('');
    var sh = (e.shows || []).map(function(s) {
      var wd = widen(s.search, s.year, s.dead, 'show'), semp = wd.step === 2, shref = wd.url;
      return '<a class="tv-tile tv-show" tabindex="0" href="' + esc(shref) + '"><div><div style="font-size:17px;font-weight:700">' + esc(s.name) + '</div><div class="b" style="font-size:12px;font-weight:600;color:#9AA6B4;margin-top:2px">' + esc(s.sub || '') + (semp ? ' · ' + esc(T('year page', '年別ページ')) : (wd.step === 1 ? ' · ' + esc(T('all years', '全年')) : '')) + '</div></div><div class="w">' + esc(s.when || '') + '</div></a>';
    }).join('');
    if (NS) { var fcN = N.factions(e, SC); if (fcN) fc = fcN; }   // 2.130.0: an era with no faction picks keeps its own tiles
    if (SC) h += '<div class="tv-cols"><div class="tv-col" style="flex:2 1 0">' + left + '</div><div class="tv-col" style="flex:1 1 0">' + sec(T('Impactful factions', '主なユニット'), '', fc) + '</div></div>' + N.picks(e) + '<div class="tv-sec">' + N.stats(e) + '</div>';   // 2.110.0: the era in numbers at the very bottom
    else h += '<div class="tv-cols"><div class="tv-col" style="flex:1.45 1 0">' + left + '</div><div class="tv-col" style="flex:1 1 0">' + sec(T('Impactful factions', '主なユニット'), '', fc) + '</div><div class="tv-col" style="flex:1 1 0">' + sec(T('Must-see shows', '必見の大会'), '', sh) + '</div></div>';
    scroller.innerHTML = h;
    if (NS && N.fill) N.fill(scroller);   // 2.109.1: cut-outs and logos after the page is drawn
    // StarScope's list (assets/starcards.js) loads after this script: draw again once it is there, if focus is
    // still on the era chips.
    if (NS && !SC && N.scopePending(e) && !scopeWait) {
      scopeWait = setInterval(function() {
        scopeTries++;
        if (window.__tvScopeIdx || scopeTries > 20) {
          clearInterval(scopeWait);
          if (!window.__tvScopeIdx) return;
          var ae = document.activeElement, onChip = !ae || ae === document.body || (ae.classList && ae.classList.contains('tv-chip'));
          if (onChip && N.scopeOn(eraOf(cur) || e)) { render(); var c = root.querySelector('.tv-chip[data-era="' + cur + '"]'); if (c) focusEl(c); }
        }
      }, 300);
    }
  }
  var scopeWait = null, scopeTries = 0;

  function items() { return Array.prototype.slice.call(root.querySelectorAll('a[tabindex]')); }
  // 2.111.0: sideways rows (top rated). A card scrolled out of its row only counts for Left/Right inside that row, so
  // Up and Down land on a card that can be seen.
  function hrowOf(el) { return el && el.closest ? el.closest('.tvn-hr') : null; }
  function shown(it, ae, k) {
    var hr = hrowOf(it);
    if (!hr || ((k === 37 || k === 39) && hr === hrowOf(ae))) return true;
    var r = it.getBoundingClientRect(), b = hr.getBoundingClientRect();
    return r.left >= b.left - 2 && r.right <= b.right + 2;
  }
  function focusEl(el) {
    if (!el) return;
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
    var hr = hrowOf(el);
    if (hr) {
      var cr = el.getBoundingClientRect(), hb = hr.getBoundingClientRect(), pad = 12;
      if (cr.left < hb.left + pad) hr.scrollLeft -= hb.left + pad - cr.left;
      else if (cr.right > hb.right - pad) hr.scrollLeft += cr.right - hb.right + pad;
    }
    var r = el.getBoundingClientRect(), vh = window.innerHeight;
    if (r.top < 40) scroller.scrollTop += r.top - 40;
    else if (r.bottom > vh - 40) scroller.scrollTop += r.bottom - vh + 40;
  }
  // Left/Right: along the row first. Up/Down: the nearest item above or below that overlaps this one sideways
  // (so Down goes straight down); only when nothing overlaps, the nearest by distance.
  function geoNext(cur0, k, list) {
    var cr = cur0.getBoundingClientRect(), cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
    var best = null, bs = 1e9, rowBest = null, rowBs = 1e9, ovBest = null, ovBs = 1e9;
    list.forEach(function(it) {
      if (it === cur0) return;
      var r = it.getBoundingClientRect(), dx = r.left + r.width / 2 - cx, dy = r.top + r.height / 2 - cy, prim;
      if (k === 37 || k === 39) {
        var ov = Math.min(r.bottom, cr.bottom) - Math.max(r.top, cr.top);
        if (ov > 0.5 * Math.min(r.height, cr.height) && (k === 39 ? dx > 4 : dx < -4)) { var a = Math.abs(dx); if (a < rowBs) { rowBs = a; rowBest = it; } }
        return;
      }
      if (k === 40) { if (dy <= 4 || r.top < cr.bottom - 4) return; prim = dy; } else { if (dy >= -4 || r.bottom > cr.top + 4) return; prim = -dy; }
      var hov = Math.min(r.right, cr.right) - Math.max(r.left, cr.left);
      if (hov > 4) { var sc2 = prim * 1000 + Math.abs(dx); if (sc2 < ovBs) { ovBs = sc2; ovBest = it; } }
      var sc = prim + Math.abs(dx) * 2;
      if (sc < bs) { bs = sc; best = it; }
    });
    return rowBest || ovBest || best;
  }
  function chooseEra(n) {
    var e = eraOf(n);
    if (!e) return;
    cur = n;
    notice = e.reigns ? '' : T('Era ' + n + ' is not built yet.', '時代' + n + 'はまだ準備中です。');
    render();
    var c = root.querySelector('.tv-chip[data-era="' + n + '"]');
    if (c) focusEl(c);
    scroller.scrollTop = 0;
  }

  window.addEventListener('keydown', function(e) {
    if (!document.getElementById('tv-era') || menuOpen()) return;
    var k = e.keyCode, ae = document.activeElement;
    var stop = function() { e.preventDefault(); e.stopImmediatePropagation(); };
    if (!ae || !root.contains(ae) || ae === document.body) return;
    var isChip = ae.classList.contains('tv-chip');
    if (isChip && (k === 13 || k === 23)) { stop(); chooseEra(parseInt(ae.getAttribute('data-era'), 10)); return; }
    if (k === 13 || k === 23) return;   // a link: the browser opens it
    if (k === 37 || k === 38 || k === 39 || k === 40) {
      stop();
      if (k === 38) { var ar = ae.getBoundingClientRect(); if (ar.bottom < 40) { focusEl(ae); return; } }   // scrolled to the bottom: Up first brings focus back into view
      var nx = geoNext(ae, k, items().filter(function(it) { return shown(it, ae, k); }));
      if (isChip && (k === 37 || k === 39) && nx && nx.classList.contains('tv-chip')) { chooseEra(parseInt(nx.getAttribute('data-era'), 10)); return; }
      if (nx) focusEl(nx);
      else if (k === 37 && window.__tvOpenMenu) window.__tvOpenMenu();
      else if (k === 38) scroller.scrollTop = 0;
      // 2.110.1: nothing focusable further down (the era in numbers, the era picks): Down scrolls to the bottom, Up comes back.
      else if (k === 40) scroller.scrollTop = scroller.scrollHeight;
    }
  }, true);

  render();
  var tries = 0;
  var tm = setInterval(function() {
    tries++;
    var ae = document.activeElement;
    if (menuOpen() || (ae && root.contains(ae) && ae !== document.body)) { if (tries > 6) clearInterval(tm); return; }
    var c = ALL ? root.querySelector('a[tabindex]') : root.querySelector('.tv-chip[data-era="' + cur + '"]');
    if (c) focusEl(c);
    if (tries > 10) clearInterval(tm);
  }, 300);
})();
    """.trimIndent()

    // Factions page: reached from the menu's Factions entry (a search page address carrying "tvfaction=<id>").
    // The faction's members are listed on the left (they stay put); OK or Right on one loads that member's videos
    // into a grid on the right, one page at a time as the remote reaches the bottom. The names come from the
    // app's factions.json; nothing is requested until a member is chosen, and never more than one request at once.
    private val factionJs = """
(function(){
  if (window.__tvFaction) return;
  var mm = /[?&]tvfaction=([A-Za-z0-9_-]+)/.exec(location.search);
  if (!mm || location.pathname.indexOf('/contents/search') !== 0) return;
  if (!window.AndroidHost || !AndroidHost.factionsJson) return;
  var data = null;
  try { data = JSON.parse(AndroidHost.factionsJson()); } catch (e) {}
  var fac = null;
  ((data && data.factions) || []).forEach(function(f) { if (f.id === mm[1]) fac = f; });
  if (!fac || !fac.members || !fac.members.length) return;
  window.__tvFaction = true;
  window.__tvInfiniteScroll = true;   // the site's own result list is not used; this page loads its own pages
  var logoSrc = '';
  try { logoSrc = AndroidHost.factionLogo(fac.id) || ''; } catch (e) {}

  var GAP_MS = 1200;                 // pause between two requests to the site
  var CACHE_KEY = 'tvFacCacheV2', BLOCK_KEY = 'tvFacBlockUntilV1';
  var CACHE_TTL = 12 * 3600 * 1000;
  var MAX_SAVED = 40;                // videos kept per member on the TV (the first pages only)

  function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
  function T(en, ja) { return isJa() ? ja : en; }
  function esc(t) { return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }
  function lsGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function lsSet(k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
  function menuOpen() { return document.documentElement.classList.contains('tv-sm-open'); }
  function absUrl(u) { try { return new URL(u, location.origin).href; } catch (e) { return u; } }
  function clean(t) {
    return (t || '').replace(/月額見放題/g, '')
      .replace(/Unlimited viewing for a monthly fee/gi, '')
      .replace(/Monthly subscription available/gi, '')
      .replace(/Monthly subscription/gi, '')
      .replace(/\s+/g, ' ').trim();
  }

  var st = document.createElement('style');
  st.textContent = [
    '#tv-fac{position:fixed;left:0;top:0;right:0;bottom:0;z-index:99000;background:#0B1118;color:#ffffff;display:flex;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-fac, #tv-fac *{word-break:normal !important;overflow-wrap:normal !important;hyphens:none !important;}',
    '#tv-fac-nav{flex:0 0 330px;box-sizing:border-box;padding:30px 20px 20px 30px;display:flex;flex-direction:column;min-height:0;border-right:1px solid #222b36;}',
    '#tv-fac .tv-fh-brandwrap{display:flex;justify-content:center;align-items:center;margin:0 0 16px 0;}',
    '#tv-fac .tv-fh-brand{max-width:100%;max-height:130px;object-fit:contain;}',
    '#tv-fac .tv-fh{display:flex;align-items:center;gap:14px;margin:0 0 18px 8px;min-height:48px;}',
    '#tv-fac .tv-fh-bar{flex:0 0 auto;width:8px;align-self:stretch;min-height:40px;background:#F4C242;}',
    '#tv-fac .tv-fh-name{min-width:0;font-size:26px;font-weight:700;line-height:1.15;white-space:normal;}',
    '#tv-fac-members{flex:1 1 auto;min-height:0;overflow-y:auto;scrollbar-width:none;padding:2px;}',
    '#tv-fac-members::-webkit-scrollbar{display:none;}',
    '#tv-fac .tv-fm{display:flex;align-items:center;box-sizing:border-box;min-height:50px;margin:3px 0;padding:0 14px;font-size:22px;font-weight:600;color:#c9d2dc;border:3px solid transparent;border-left:6px solid transparent;border-radius:8px;outline:none !important;cursor:pointer;}',
    '#tv-fac .tv-fm.tv-sel{color:#F4C242;border-left-color:#F4C242;}',
    '#tv-fac .tv-fm:focus{background:#172029;border-color:#F4C242;color:#ffffff;box-shadow:none !important;}',
    '#tv-fac-main{flex:1 1 auto;min-width:0;display:flex;flex-direction:column;min-height:0;}',
    '#tv-fac-title{display:flex;align-items:center;gap:14px;padding:30px 40px 6px 40px;font-size:28px;font-weight:700;}',
    '#tv-fac-title .tv-ft-bar{width:8px;height:32px;background:#F4C242;}',
    '#tv-fac-scroll{flex:1 1 auto;min-height:0;overflow-y:auto;padding:14px 40px 40px 30px;scrollbar-width:none;}',
    '#tv-fac-scroll::-webkit-scrollbar{display:none;}',
    '#tv-fac-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:22px;}',
    '#tv-fac .tv-fc{display:flex;flex-direction:column;text-decoration:none !important;color:#ffffff !important;border-radius:8px;background:#172029;outline:none !important;border:3px solid transparent;overflow:hidden;box-sizing:border-box;}',
    '#tv-fac .tv-fc:focus{border-color:#F4C242;box-shadow:none !important;}',
    '#tv-fac .tv-fc-img{width:100%;aspect-ratio:16/9;background:#172029 center/cover no-repeat;}',
    '#tv-fac .tv-fc-t{padding:10px 12px 12px 12px;font-size:15px;font-weight:700;line-height:1.3;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:4;overflow:hidden;}',
    '#tv-fac-status{padding:26px 6px;font-size:20px;color:#9aa6b4;text-align:center;}',
    '#tv-fac-empty{flex:1 1 auto;display:none;align-items:center;justify-content:center;}',
    '#tv-fac-home{flex:1 1 auto;min-height:0;display:none;overflow-y:auto;scrollbar-width:none;padding:30px 40px 40px 30px;}',
    '#tv-fac-home::-webkit-scrollbar{display:none;}',
    '#tv-fac.tv-empty #tv-fac-home{display:block;}',
    '#tv-fac .tv-hm-top{display:flex;align-items:center;gap:30px;margin:0 0 26px 0;}',
    '#tv-fac .tv-hm-logo{flex:0 0 auto;max-width:300px;max-height:190px;object-fit:contain;}',
    '#tv-fac .tv-hm-name{font-size:44px;font-weight:800;line-height:1.1;}',
    '#tv-fac .tv-hm-meta{display:flex;flex-wrap:wrap;gap:10px 28px;margin-top:14px;}',
    '#tv-fac .tv-hm-k{font-size:13px;font-weight:700;letter-spacing:1px;color:#9aa6b4;}',
    '#tv-fac .tv-hm-v{font-size:22px;font-weight:700;color:#fff;margin-top:2px;}',
    '#tv-fac.tv-scope #tv-fb, #tv-fac.tv-scope #tv-fbc{display:none !important;}',
    '#tv-fac-main > .tv-sf{margin:6px 40px 12px 30px;}',
    '#tv-fac.tv-empty #tv-fac-main > .tv-sf{display:none;}',
    '#tv-fac .tv-hm-h{font-size:15px;font-weight:800;letter-spacing:.14em;color:#F4C242;margin:6px 0 12px 2px;}',
    '#tv-fac #tv-hm-titles{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin:0 0 26px 0;}',
    '#tv-fac .tv-hb{display:flex;align-items:center;gap:14px;box-sizing:border-box;padding:8px 12px;border-radius:8px;background:#161f2a;border:3px solid #2a323c;color:#fff !important;text-decoration:none !important;outline:none !important;min-width:0;}',
    '#tv-fac .tv-hb:focus{background:#172029;border-color:#F4C242;box-shadow:none !important;}',
    '#tv-fac .tv-hb-img{flex:0 0 auto;width:120px;height:66px;object-fit:contain;display:flex;align-items:center;justify-content:center;border-radius:6px;}',
    '#tv-fac .tv-hb-plate{background:#0f151c;border:2px solid #2a323c;box-sizing:border-box;}',
    '#tv-fac .tv-hb-x{min-width:0;display:flex;flex-direction:column;}',
    '#tv-fac .tv-hb-1{font-size:19px;font-weight:700;line-height:1.15;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
    '#tv-fac .tv-hb-2{font-size:15px;font-weight:600;color:#c9d2dc;margin-top:4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}',
    '#tv-fac .tv-hb-3{font-size:13px;font-weight:700;color:#F4C242;margin-top:4px;white-space:nowrap;}',
    '#tv-fac #tv-hgrid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:22px;}',
    '#tv-fac.tv-empty #tv-fac-empty{display:flex;}',
    '#tv-fac.tv-empty #tv-fac-title, #tv-fac.tv-empty #tv-fac-scroll{display:none;}',
    '#tv-fac .tv-em{max-width:560px;text-align:center;display:flex;flex-direction:column;align-items:center;gap:22px;padding:0 30px;}',
    '#tv-fac .tv-em-name{font-size:44px;font-weight:700;line-height:1.15;}',
    '#tv-fac .tv-em-text{font-size:24px;color:#c9d2dc;line-height:1.4;}',
    // 2.121.0: complete faction history (StarScope)
    '#tv-fac .tv-hm-badge{display:inline-flex;align-items:center;gap:8px;margin-top:14px;padding:6px 14px;border:2px solid #2A323C;border-radius:20px;font-size:13px;font-weight:800;letter-spacing:1px;color:#F4C242;}',
    '#tv-fac .tv-hm-pairs{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin:0 0 26px 0;}',
    '#tv-fac .tv-hs{display:flex;flex-direction:column;justify-content:center;box-sizing:border-box;min-height:66px;padding:8px 14px;border-radius:8px;background:#161f2a;border:3px solid #2a323c;color:#fff !important;text-decoration:none !important;outline:none !important;min-width:0;}',
    '#tv-fac .tvsc-host{padding:11px 14px 13px 14px;}',
    '#tv-fac .tv-fdbg{margin-top:26px;padding:12px 16px;border-radius:12px;background:#0F151C;border:2px solid #2A323C;font-size:13px;line-height:1.5;color:#9AA6B4;white-space:pre-wrap;}',
    '#tv-fac .tv-hs:focus{background:#172029;border-color:#F4C242;box-shadow:none !important;}',
    '#tv-fac .tv-em-hint{padding:10px 22px;border-radius:28px;background:#172029;border:2px solid #2a323c;font-size:18px;font-weight:700;color:#F4C242;}'
  ].join('\n');
  (document.head || document.documentElement).appendChild(st);

  // ------------------------------------------------------------------ data
  var members = fac.members;
  var HOME = fac.home !== false;    // a faction home page (titles held, faction matches); Unaffiliated has none
  var FI = members.length;          // index of the faction's own match list, after the members
  var srcs = members.slice();
  if (HOME) srcs.push({ name: fac.name, search: fac.search || fac.name, match: fac.match || null, exclude: fac.exclude || [], alts: fac.alts || [] });
  var S = [];                       // per source (members, then the faction): { items, seen, page, more, loaded, err }
  srcs.forEach(function() { S.push({ items: [], seen: {}, page: 0, more: true, loaded: false, err: '' }); });
  var sel = -1;                     // -1 = the faction home (or the "choose a wrestler" panel without one)
  var seedIdx = HOME ? FI : 0;      // the source whose results the opened page itself holds
  function nz(t) { return String(t || '').toLowerCase().replace(/[\u2018\u2019]/g, "'").replace(/\s+/g, ' '); }
  function isWordCh(c) { return /[a-z0-9\u2605\u2606]/.test(c || ''); }
  // A name counts only as a whole word (STARS is not "5STARS"), and a title with an excluded word never counts.
  function hasWord(n, p) {
    p = nz(p);
    if (!p) return false;
    var at = n.indexOf(p);
    while (at >= 0) {
      var b = n.charAt(at - 1), a = n.charAt(at + p.length);
      var firstWord = isWordCh(p.charAt(0)), lastWord = isWordCh(p.charAt(p.length - 1));
      if ((!firstWord || !isWordCh(b)) && (!lastWord || !isWordCh(a))) return true;
      at = n.indexOf(p, at + 1);
    }
    return false;
  }
  // The site's own search decides what matches (it reads descriptions we cannot see). A faction can only list words
  // that rule a card out by its title (STARS: the 5 Star Grand Prix "RED STARS" / "BLUE STARS" blocks), and may
  // optionally require a whole word.
  function titleOk(src, t) {
    var n = nz(t);
    if ((src.exclude || []).some(function(p) { return n.indexOf(nz(p)) >= 0; })) return false;
    if (!src.match || !src.match.length) return true;
    return src.match.some(function(p) { return hasWord(n, p); });
  }
  function filtered(src) { return !!((src.match && src.match.length) || (src.exclude && src.exclude.length)); }
  function altsLeft(i) { var s = S[i]; return HOME && i === FI && s.loaded && (s.alt || 0) < ((srcs[FI].alts || []).length); }
  function canMore(i) { var s = S[i]; return !!(s && (s.more || altsLeft(i))); }
  function curSrc() { return sel >= 0 ? sel : FI; }
  var kw = /[?&]q%5Bkeyword%5D=([^&]*)/i.exec(location.search) || /[?&]q\[keyword\]=([^&]*)/i.exec(location.search);
  if (kw) {
    var want = ''; try { want = decodeURIComponent(kw[1].replace(/\+/g, ' ')); } catch (e) {}
    srcs.forEach(function(m, i) { if (m.search === want) seedIdx = i; });
  }

  function readCache() { try { return JSON.parse(lsGet(CACHE_KEY) || '{}') || {}; } catch (e) { return {}; } }
  function writeCache(term, s) {
    var c = readCache();
    c[term] = { t: Date.now(), items: s.items.slice(0, MAX_SAVED), more: s.more };
    var keys = Object.keys(c);
    if (keys.length > 80) {
      keys.sort(function(a, b) { return c[a].t - c[b].t; });
      for (var i = 0; i < keys.length - 80; i++) delete c[keys[i]];
    }
    lsSet(CACHE_KEY, JSON.stringify(c));
  }

  function parseCards(doc) {
    var scope = doc.querySelector('.content-list, [class*="content-list"]') || doc;
    var nodes = scope.querySelectorAll('.content-list-item, article');
    var out = [], seen = {};
    Array.prototype.forEach.call(nodes, function(item) {
      if (item.closest && item.closest('.slick-cloned')) return;
      var link = item.querySelector('a[href*="/contents/"], a[href*="/set/"]');
      if (!link) return;
      var href = absUrl(link.getAttribute('href') || '');
      if (!href || seen[href]) return;
      seen[href] = true;
      var bg = '';
      var th = item.querySelector('[style*="background-image"]');
      if (th) {
        var m = (th.style.backgroundImage || '').match(/url\(['"]?(.*?)['"]?\)/);
        if (m && m[1]) bg = m[1];
      }
      if (!bg) {
        var img = item.querySelector('img');
        if (img) bg = img.getAttribute('data-src') || img.getAttribute('data-lazy') || img.getAttribute('data-original') || img.getAttribute('src') || '';
      }
      if (bg.indexOf('data:') === 0) bg = '';
      if (bg) bg = absUrl(bg);
      var tEl = item.querySelector('h3, h4, .ttl-xs, .content-title, .content-info-box');
      var title = clean(tEl ? tEl.textContent : item.textContent) || 'Stardom World Video';
      out.push({ href: href, title: title, bgUrl: bg });
    });
    return out;
  }
  function hasNext(doc) {
    return !!doc.querySelector('a[rel="next"], .pagination a.next, .pagination .next a, li.next a');
  }

  // ------------------------------------------------------------------ requests: one at a time, spaced out
  var busy = false, lastReq = 0;
  function blockedFor() {
    var until = parseInt(lsGet(BLOCK_KEY) || '0', 10) || 0;
    return until > Date.now() ? Math.ceil((until - Date.now()) / 60000) : 0;
  }
  function blockNow(mins) { lsSet(BLOCK_KEY, String(Date.now() + mins * 60000)); }

  function fetchPage(term, page, cb) {
    var url = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(term) + (page > 1 ? '&page=' + page : '');
    (window.__tvFetch || fetch)(url, { credentials: 'include' }).then(function(res) {
      if (res.status === 429 || res.status === 403 || res.status === 503) { blockNow(10); throw 'blocked'; }
      if (!res.ok) throw 'http';
      if (res.redirected && /login|sign_in|signin/.test(res.url)) throw 'login';
      return res.text();
    }).then(function(html) {
      var doc = new DOMParser().parseFromString(html, 'text/html');
      var items = parseCards(doc);
      if (!items.length && /captcha|verify you are human|are you a robot/i.test(html)) { blockNow(10); throw 'blocked'; }
      var more = hasNext(doc) || items.length >= 12;
      cb('', items, more);
    }).catch(function(err) { cb(typeof err === 'string' ? err : 'error'); });
  }

  // Loads the next page of member i (the first one when nothing is loaded yet). done(newItems) afterwards.
  function loadNext(i, done) {
    var s = S[i];
    if (s.loading) return;
    if (SCOPE) {   // 2.121.0: a complete faction history asks the site nothing; 2.121.2: its cards come 24 at a time
      var add = (s.all || []).slice(s.items.length, s.items.length + 24);
      add.forEach(function(it) { s.items.push(it); });
      s.more = s.items.length < (s.all || []).length; s.loaded = true;
      if (done) done(add);
      return;
    }
    if (busy) { setTimeout(function() { loadNext(i, done); }, 400); return; }
    if (!s.more && s.loaded && altsLeft(i)) { s.alt = (s.alt || 0) + 1; s.page = 0; s.more = true; }   // the main name is used up: the next spelling
    if (!s.more && s.loaded) { if (done) done([]); return; }
    var term = (i === FI && s.alt) ? srcs[FI].alts[s.alt - 1] : srcs[i].search;
    var wait = blockedFor();
    if (wait) { s.err = 'blocked'; if (done) done([]); return; }
    // first page: the saved copy, if fresh, costs no request
    if (!s.loaded) {
      var c = readCache()[srcs[i].search];
      if (c && c.items && c.items.length && Date.now() - c.t < CACHE_TTL) {
        c.items.forEach(function(it) { if (titleOk(srcs[i], it.title) && !s.seen[it.href]) { s.seen[it.href] = 1; s.items.push(it); } });
        s.page = 1; s.more = !!c.more; s.loaded = true; s.err = '';
        if (done) done(s.items.slice());
        return;
      }
    }
    s.loading = true; busy = true;
    var go = function() {
      lastReq = Date.now();
      fetchPage(term, s.page + 1, function(err, items, more) {
        s.loading = false; busy = false;
        if (err) { s.err = err; if (done) done([]); return; }
        s.err = '';
        if (filtered(srcs[i])) items = items.filter(function(it) { return titleOk(srcs[i], it.title); });
        var added = [];
        items.forEach(function(it) { if (!s.seen[it.href]) { s.seen[it.href] = 1; s.items.push(it); added.push(it); } });
        s.page += 1; s.loaded = true;
        s.more = filtered(srcs[i]) ? (more && s.page < 6) : (more && added.length > 0);   // a name-filtered list can have empty pages
        if (s.page === 1 && !s.alt) writeCache(srcs[i].search, s);
        if (done) done(added);
      });
    };
    var gap = lastReq + GAP_MS - Date.now();
    if (gap > 0) setTimeout(go, gap); else go();
  }

  // ------------------------------------------------------------------ page
  var root = document.createElement('div');
  root.id = 'tv-fac';
  var head = '';
  // Builds that may show logos: the logo, centered, above the name; the name is laid out the same either way.
  if (logoSrc) head += '<div class="tv-fh-brandwrap"><img class="tv-fh-brand" src="' + esc(logoSrc) + '" alt=""></div>';
  head += '<div class="tv-fh"><span class="tv-fh-bar"></span><div class="tv-fh-name notranslate" translate="no">' + esc(fac.name) + '</div></div>';
  var mh = '';
  if (HOME) mh += '<div class="tv-fm" tabindex="0" role="button" data-i="-1">' + esc(T('Faction home', 'ユニットホーム')) + '</div>';
  members.forEach(function(m, i) {
    mh += '<div class="tv-fm notranslate" translate="no" tabindex="0" role="button" data-i="' + i + '">' + esc(m.name) + '</div>';
  });
  root.innerHTML =
    '<div id="tv-fac-nav">' + head + '<div id="tv-fac-members">' + mh + '</div></div>' +
    '<div id="tv-fac-main"><div id="tv-fac-title"><span class="tv-ft-bar"></span><span id="tv-fac-name" class="notranslate" translate="no"></span></div>' +
    '<div id="tv-fac-scroll"><div id="tv-fac-grid"></div><div id="tv-fac-status"></div></div>' +
    (HOME ? '<div id="tv-fac-home"></div>' : '') +
    '<div id="tv-fac-empty"' + (HOME ? ' style="display:none !important"' : '') + '><div class="tv-em"><div class="tv-em-name notranslate" translate="no">' + esc(fac.name) + '</div>' +
    '<div class="tv-em-text">' + esc(T('Choose a wrestler on the left to see their videos.', '\u5de6\u306e\u9078\u624b\u3092\u9078\u3093\u3067\u52d5\u753b\u3092\u898b\u307e\u3057\u3087\u3046\u3002')) + '</div>' +
    '<div class="tv-em-hint">\u2190 ' + esc(T('Up / Down to browse, OK or Right to open', '\u4e0a\u4e0b\u3067\u9078\u629e\u3001OK\u304b\u53f3\u3067\u958b\u304f')) + '</div></div></div></div>';
  root.classList.add('tv-empty');
  (document.body || document.documentElement).appendChild(root);
  document.documentElement.style.overflow = 'hidden';
  var logoImg = root.querySelector('.tv-fh-brand'); // not named *logo*: the app's header-logo swap would replace it
  if (logoImg) logoImg.addEventListener('error', function() {
    var w = logoImg.parentNode;
    if (w && w.parentNode) w.parentNode.removeChild(w);
  });

  var nav = root.querySelector('#tv-fac-members');
  var grid = root.querySelector('#tv-fac-grid');
  var status = root.querySelector('#tv-fac-status');
  var scroller = root.querySelector('#tv-fac-scroll');
  var nameEl = root.querySelector('#tv-fac-name');
  var fmEls = Array.prototype.slice.call(root.querySelectorAll('.tv-fm'));
  var OFF = HOME ? 1 : 0;           // member i sits at fmEls[i + OFF]; the Faction home row is fmEls[0]
  var homeEl = root.querySelector('#tv-fac-home');
  var hgrid = null, hstatus = null;

  function cardHtml(it) {
    var sc = it.v && window.__tvStarCard ? window.__tvStarCard.html(it.v) : '';   // 2.121.2: StarScope cards on a complete faction history
    return '<a class="tv-fc" tabindex="0" href="' + esc(it.href) + '"><div class="tv-fc-img' + (it.v && window.__tvStarCard && window.__tvStarCard.enCls ? window.__tvStarCard.enCls(it.v) : '') + '" style="' + (it.bgUrl ? 'background-image:url(' + esc(it.bgUrl) + ');' : '') + '">' + (it.v && window.__tvStarCard && window.__tvStarCard.en ? window.__tvStarCard.en(it.v) : '') + '</div>' + (sc ? '<div class="tvsc-host">' + sc + '</div>' : '<div class="tv-fc-t">' + esc(it.title) + '</div>') + '</a>';
  }
  function cards() { return Array.prototype.slice.call(grid.children); }
  function setStatus(i) {
    var s = S[i];
    var t = '';
    var stEl = (HOME && i === FI) ? hstatus : status;
    if (!stEl) return;
    if (s.loading) t = T('Loading...', '読み込み中...');
    else if (s.err === 'blocked') t = T('The site asked us to slow down. Try again in a few minutes.', 'サイトからアクセス制限がかかりました。数分後にお試しください。');
    else if (s.err === 'login') t = T('Please log in to see these videos.', 'ログインしてください。');
    else if (s.err) t = T('Could not load. Press OK on the name to try again.', '読み込めませんでした。名前でOKを押して再試行。');
    else if (s.loaded && !s.items.length) t = (HOME && i === FI) ? T('No faction matches found.', 'ユニットの試合は見つかりませんでした。') : T('No videos found for this name.', '動画が見つかりませんでした。');
    stEl.textContent = t;
  }
  function renderGrid() {
    var s = S[sel];
    var h = '';
    s.items.forEach(function(it) { h += cardHtml(it); });
    grid.innerHTML = h;
    scroller.scrollTop = 0;
    setStatus(sel);
  }
  function markSel() {
    fmEls.forEach(function(el, k) { el.classList.toggle('tv-sel', k - OFF === sel); });
    root.classList.toggle('tv-empty', sel < 0);
    nameEl.textContent = sel >= 0 ? members[sel].name : '';
  }
  function focusEl(el, mode) {
    if (!el) return;
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
    try { el.scrollIntoView({ block: mode || 'nearest' }); } catch (e) {}
  }
  function focusNav() { focusEl(fmEls[sel >= 0 ? sel + OFF : 0]); }
  window.__tvFacFocusNav = function() { focusNav(); };
  window.__tvFacBase = function() { return sel >= 0 ? members[sel].search : ''; };
  function inNav(el) { return !!(el && el.classList && el.classList.contains('tv-fm')); }
  function inGrid(el) { return !!(el && el.classList && el.classList.contains('tv-fc') && el.parentNode === grid); }
  function inHome(el) { return !!(HOME && homeEl && el && homeEl.contains(el)); }

  function cols() {
    var c = grid.children;
    if (!c.length) return 1;
    var top = c[0].offsetTop, n = 0;
    while (n < c.length && c[n].offsetTop === top) n++;
    return Math.max(1, n);
  }

  function more(i) {
    var s = S[i];
    if (s.loading || s.queued || !canMore(i) || !s.loaded) return;
    s.queued = true;
    ((HOME && i === FI) ? hstatus : status).textContent = T('Loading...', '\u8aad\u307f\u8fbc\u307f\u4e2d...');
    loadNext(i, function(added) {
      s.queued = false;
      if (i !== curSrc()) return;
      if (added.length) {
        var h = ''; added.forEach(function(it) { h += cardHtml(it); });
        (HOME && i === FI ? hgrid : grid).insertAdjacentHTML('beforeend', h);
      }
      setStatus(i);
      if (HOME && i === FI) setTimeout(fillHome, 200);
    });
  }

  // ------------------------------------------------------------------ faction home
  var TITLE_IDS = ['world', 'wonder', 'goddess', 'artist', 'future', 'highspeed', 'newblood', 'kawaii'];
  // Titles whose current champion (or any member of the current champion team) belongs to this faction.
  // Read from the app's own lineage files: no request.
  function heldTitles() {
    var out = [], names = {};
    members.forEach(function(m) { names[nz(m.name)] = 1; names[nz(m.search)] = 1; });
    TITLE_IDS.forEach(function(id) {
      var LN = null;
      try { LN = JSON.parse(AndroidHost.lineageJson(id)); } catch (e) { LN = null; }
      if (!LN || !LN.reigns || !LN.reigns.length) return;
      var r = LN.reigns[LN.reigns.length - 1];
      if (r.end) return;
      var who = String(r.champ || '').split(/\s*(?:&|,)\s*/);
      if (!who.some(function(n) { return names[nz(n)]; })) return;
      var w = r.won.split('-');
      var belt = ''; try { belt = AndroidHost.beltDataUri ? AndroidHost.beltDataUri(id) : ''; } catch (e) { belt = ''; }
      out.push({ id: id, name: String(isJa() && LN.ja ? LN.ja : LN.title).replace(/ Championship$/, ''),
        holder: r.team ? r.team : r.champ, n: r.n, belt: belt,
        days: Math.max(0, Math.floor((Date.now() - Date.UTC(+w[0], +w[1] - 1, +w[2])) / 86400000)),
        def: r.defCount != null ? r.defCount : (r.defences || []).length });
    });
    return out;
  }
  function ordinal(n) { return n + (n % 100 >= 11 && n % 100 <= 13 ? 'th' : ['th', 'st', 'nd', 'rd'][n % 10 > 3 ? 0 : n % 10]); }
  function titleCardHtml(t) {
    var pic = t.belt ? '<img class="tv-hb-img" src="' + esc(t.belt) + '" alt="">'
      : '<span class="tv-hb-img tv-hb-plate"><svg width="34" height="34" viewBox="0 0 24 24" fill="none" stroke="#F4C242" stroke-width="1.6" stroke-linejoin="round" aria-hidden="true"><path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"/></svg></span>';
    return '<a class="tv-hb" tabindex="0" href="' + esc(absUrl('/mypage?tvch=' + t.id)) + '">' + pic + '<span class="tv-hb-x">' +
      '<span class="tv-hb-1 notranslate" translate="no">' + esc(t.name) + '</span>' +
      '<span class="tv-hb-2 notranslate" translate="no">' + esc(t.holder) + ' \u00b7 ' + esc(T(ordinal(t.n) + ' reign', '\u7b2c' + t.n + '\u4ee3')) + '</span>' +
      '<span class="tv-hb-3">' + esc(T('Day ' + t.days + ' \u00b7 ' + t.def + (t.def === 1 ? ' defence' : ' defences'), t.days + '\u65e5\u76ee \u00b7 \u9632\u885b' + t.def + '\u56de')) + '</span></span></a>';
  }
  function metaHtml(k, v) { return '<div><div class="tv-hm-k">' + esc(k) + '</div><div class="tv-hm-v notranslate" translate="no">' + esc(v) + '</div></div>'; }
  function buildHome() {
    var meta = '';
    if (fac.founded) meta += metaHtml(T(fac.former ? 'FORMED' : 'FOUNDED', '結成'), fac.founded);
    if (fac.former && fac.disbanded) meta += metaHtml(T('DISBANDED', '解散'), fac.disbanded);
    var capList = fac.captain ? [fac.captain] : (fac.captains || []);
    if (capList.length) meta += metaHtml(T(capList.length > 1 ? 'CAPTAINS' : 'CAPTAIN', 'キャプテン'), capList.join(', '));
    meta += metaHtml(T('MEMBERS', 'メンバー'), String(members.length));
    var held = fac.former ? [] : heldTitles();
    homeEl.innerHTML =
      '<div class="tv-hm-top">' + (logoSrc ? '<img class="tv-hm-logo" src="' + esc(logoSrc) + '" alt="">' : '') +
      '<div><div class="tv-hm-name notranslate" translate="no">' + esc(fac.name) + '</div><div class="tv-hm-meta">' + meta + '</div></div></div>' +
      (held.length ? '<div class="tv-hm-h">' + esc(T('TITLES HELD', '保持王座')) + '</div><div id="tv-hm-titles">' + held.map(titleCardHtml).join('') + '</div>' : '') +
      '<div class="tv-hm-h">' + esc(T('FACTION MATCHES', 'ユニットの試合')) + '</div><div id="tv-hgrid"></div><div class="tv-hstatus"></div>';
    hgrid = homeEl.querySelector('#tv-hgrid');
    hstatus = homeEl.querySelector('.tv-hstatus');
    var lg = homeEl.querySelector('.tv-hm-logo');
    if (lg) lg.addEventListener('error', function() { if (lg.parentNode) lg.parentNode.removeChild(lg); });
  }
  function renderHomeGrid() {
    var s = S[FI], h = '';
    s.items.forEach(function(it) { h += cardHtml(it); });
    hgrid.innerHTML = h;
    setStatus(FI);
    setTimeout(fillHome, 200);
  }
  // A faction that has no search of its own (Itoh Respect Gundan: "2 of 3" names, then the next pair) shows its
  // first spelling's videos and goes on to the next spelling by itself while fewer than one screen is loaded.
  function fillHome() {
    if (!HOME) return;
    var s = S[FI];
    if (!s || !s.loaded || s.loading || s.queued || s.err) return;
    if (s.items.length < 12 && canMore(FI)) more(FI);
  }
  function homeFocusables() {
    return Array.prototype.slice.call(homeEl.querySelectorAll('.tv-hb, .tv-hs, .tv-sfb, .tv-sfx, #tv-hgrid .tv-fc'));
  }
  // Straight across the row first, then the nearest item in that direction.
  function geoNext(cur, k, list) {
    var cr = cur.getBoundingClientRect(), cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
    var best = null, bs = 1e9, rowBest = null, rowBs = 1e9;
    list.forEach(function(it) {
      if (it === cur) return;
      var r = it.getBoundingClientRect(), dx = r.left + r.width / 2 - cx, dy = r.top + r.height / 2 - cy, prim, orth;
      if (k === 37 || k === 39) {
        var ov = Math.min(r.bottom, cr.bottom) - Math.max(r.top, cr.top);
        if (ov > 0.5 * Math.min(r.height, cr.height) && (k === 39 ? dx > 4 : dx < -4)) { var a = Math.abs(dx); if (a < rowBs) { rowBs = a; rowBest = it; } }
        return;
      }
      if (k === 40) { if (dy <= 4) return; prim = dy; } else { if (dy >= -4) return; prim = -dy; }
      orth = Math.abs(dx);
      var sc = prim + orth * 2;
      if (sc < bs) { bs = sc; best = it; }
    });
    return rowBest || best;
  }
  function openHome(enter) {
    sel = -1;
    markSel();
    if (enter) { var f = homeFocusables()[0]; if (f) focusEl(f, 'center'); }
  }

  // Opens member i: its saved/loaded videos at once, or one request when it has never been opened.
  function openMember(i, enter) {
    sel = i;
    markSel();
    var s = S[i];
    if (SCOPE && FBM && s.base) FBM.items(s.base);   // 2.131.0: this member's matches through the filters already chosen
    if (s.err && !s.loaded) { s.err = ''; }
    if (s.loaded) {
      renderGrid();
      if (enter) { var f = grid.firstElementChild; if (f) focusEl(f, 'center'); }
      return;
    }
    grid.innerHTML = '';
    status.textContent = T('Loading...', '読み込み中...');
    loadNext(i, function() {
      if (i !== sel) return;
      renderGrid();
      var ae = document.activeElement;
      if (enter && (inNav(ae) || !ae || ae === document.body)) { var f2 = grid.firstElementChild; if (f2) focusEl(f2, 'center'); }
    });
  }

  // ------------------------------------------------------------------ keys
  window.addEventListener('keydown', function(e) {
    if (!document.getElementById('tv-fac') || menuOpen()) return;
    var k = e.keyCode, ae = document.activeElement;
    var stop = function() { e.preventDefault(); e.stopImmediatePropagation(); };
    if (inNav(ae)) {
      var i = parseInt(ae.getAttribute('data-i'), 10), p = fmEls.indexOf(ae);
      if (k === 40) { stop(); if (p < fmEls.length - 1) focusEl(fmEls[p + 1]); }
      else if (k === 38) { stop(); if (p > 0) focusEl(fmEls[p - 1]); }
      else if (k === 39) { stop(); if (i < 0) openHome(true); else openMember(i, true); }
      else if (k === 37) { stop(); if (window.__tvOpenMenu) window.__tvOpenMenu(); }
      else if (k === 13 || k === 23) { stop(); if (i < 0) openHome(false); else openMember(i, false); }
      return;
    }
    if (inHome(ae)) {
      if (k === 37 || k === 38 || k === 39 || k === 40) {
        stop();
        var nx = geoNext(ae, k, homeFocusables());
        if (nx) focusEl(nx, 'nearest');
        else if (k === 37) focusNav();
        else if (k === 38) { if (!(window.__tvFacFocusBar && window.__tvFacFocusBar())) homeEl.scrollTop = 0; }
        else if (k === 40 && canMore(FI)) more(FI);
        if (k !== 37 && canMore(FI) && !S[FI].loading && ae.classList.contains('tv-fc')) {
          var hl = hgrid.children, hi = Array.prototype.indexOf.call(hl, document.activeElement);
          if (hi >= 0 && hl.length - hi <= 6) more(FI);
        }
      }
      return;
    }
    if (inGrid(ae)) {
      var list = cards(), idx = list.indexOf(ae), n = cols();
      if (k === 37) {
        stop();
        if (idx % n === 0) focusNav(); else focusEl(list[idx - 1]);
      } else if (k === 39) {
        stop();
        if (idx < list.length - 1 && (idx + 1) % n !== 0) focusEl(list[idx + 1]);
      } else if (k === 38) {
        stop();
        if (idx - n >= 0) focusEl(list[idx - n], 'nearest');
        else if (!(window.__tvFacFocusBar && window.__tvFacFocusBar())) scroller.scrollTop = 0;
      } else if (k === 40) {
        stop();
        var row = Math.floor(idx / n), last = Math.floor((list.length - 1) / n);
        if (row < last) focusEl(list[Math.min(idx + n, list.length - 1)], 'nearest');
        else if (S[sel].more) more(sel);
      }
      // Prefetch the next page while the last two rows are on screen
      if ((k === 38 || k === 39 || k === 40) && S[sel].more && !S[sel].loading) {
        var nowIdx = cards().indexOf(document.activeElement);
        if (nowIdx >= 0 && cards().length - nowIdx <= n * 2) more(sel);
      }
    }
  }, true);

  // ------------------------------------------------------------------ complete faction history (2.121.0, StarScope)
  // A faction that started inside StarScope's run of complete years (factions.json "founded" in or after the first
  // complete year, and its first unit match logged on or after that year's first day) has every unit match in the
  // index. Its home then shows those matches (no site search), a header strip, the pairs that teamed most and the
  // factions it faced most; choosing a member shows that member's unit matches. Members stay factions.json's own.
  // A unit match: a side with two or more wrestlers carrying this faction (assets/starcards.js X.unitSide).
  var SCOPE = null;
  function scopeItem(X, x) { var it = X.item(x); return { href: it.h, title: it.t, bgUrl: it.b, v: x.v }; }
  var SCOPE_WHY = '';   // why this page is (or isn't) a complete faction history, for the debug block
  function scopePlan(X) {
    var from = X.from ? X.from() : '';
    if (!from || !X.unitSide) { SCOPE_WHY = 'no complete years on this TV (from: ' + (from || 'none') + ')'; return null; }
    if (fac.founded && String(fac.founded) < from.slice(0, 4)) { SCOPE_WHY = 'founded ' + fac.founded + ', before the complete years (' + from + ')'; return null; }
    // 3.6.8: only the cards where this faction could have a side (X.unitHint), not the whole list
    // 3.6.14: and on a later visit only its own unit matches, kept from the first (with the list's stamp and the factions
    // file): Cosmic Angels read 3,462 candidate cards each time. Each card is still tested.
    var kept = facKept(), hint = kept.ids ? { ids: kept.ids } : (X.unitHint ? { units: [X.unitHint(fac.id)] } : null);
    var U = X.find(function(v) { return (v.p || []).some(function(sd, i) { return X.unitSide(v, i, fac.id); }); }, false, hint);
    if (!kept.ids && kept.sig) facKeep(kept.sig, U.map(function(x) { return x.id; }));
    if (!U.length) { SCOPE_WHY = 'no unit matches found in StarScope (complete from ' + from + ')'; return null; }
    var once = X.oneEach ? X.oneEach(U) : U, first = '';
    once.forEach(function(x) { var d = String(x.v.d || ''); if (d && (!first || d < first)) first = d; });
    if (!first || first < from) { SCOPE_WHY = 'first unit match ' + first + ' is before ' + from; return null; }
    SCOPE_WHY = 'complete faction history: ' + once.length + ' unit matches, ' + U.length + ' videos, first ' + first + ', complete from ' + from + (X.thru ? ' through ' + X.thru() : '');
    return { from: from, thru: X.thru ? X.thru() : '', U: U, once: once, first: first };
  }
  // 3.6.14: this faction's unit matches as kept from an earlier visit: { sig, ids } (ids only while the list and the
  // factions file are the same as then; sig empty when the list's stamp can't be told)
  var FK_KEY = 'tvFacIdsV1';
  function fkHash(s) { var h = 2166136261; s = String(s || ''); for (var i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619) >>> 0; } return h.toString(36); }
  function facKept() {
    var k = window.__tvScopeKey ? window.__tvScopeKey() : '';
    if (!k) return { sig: '', ids: null };
    var fj = ''; try { fj = AndroidHost.factionsJson() || ''; } catch (e) { fj = ''; }
    var sig = k + '|' + fkHash(fj), ids = null;
    try { var c = JSON.parse(lsGet(FK_KEY) || 'null'); if (c && c.s === sig && c.f && Array.isArray(c.f[fac.id])) ids = c.f[fac.id]; } catch (e) {}
    return { sig: sig, ids: ids };
  }
  function facKeep(sig, ids) {
    try {
      var c = JSON.parse(lsGet(FK_KEY) || 'null');
      if (!c || c.s !== sig || !c.f) c = { s: sig, f: {} };
      c.f[fac.id] = ids;
      lsSet(FK_KEY, JSON.stringify(c));
    } catch (e) {}
  }
  // 3.6.9: a faction as a card names it (full name, or id) -> its id
  function facIdOf(x) {
    if (!x) return '';
    var l = (data && data.factions) || [];
    for (var i = 0; i < l.length; i++) if (l[i].id === x || l[i].name === x) return l[i].id;
    return x;
  }
  // The wrestlers on this faction's side of a unit match (name keys), and the factions on the other unit sides.
  function scopeSides(X, v) {
    var mine = null, others = [];
    (v.p || []).forEach(function(sd, i) {
      if (!mine && X.unitSide(v, i, fac.id)) { mine = { i: i, sd: sd }; return; }
      var fa = v.x && v.x.fa ? v.x.fa[i] : null, f0 = '';
      if (fa && sd.length >= 2) { f0 = fa[0] || ''; if (!f0 || !fa.every(function(f) { return f === f0; })) f0 = ''; }
      f0 = facIdOf(f0);   // 3.6.9: the cards name factions by their full name; the page keeps them by id
      if (f0 && f0 !== fac.id) others.push(f0);
    });
    return { mine: mine, others: others };
  }
  function scopeApply(X, P) {
    SCOPE = P;
    function kk(k) { return String(k || '').normalize('NFKC').toLowerCase().replace(/[\s・·.．★☆_-]+/g, ''); }   // as the index keys its names
    var keysOf = members.map(function(m) { return [kk(m.name), kk(m.search)]; });
    // the faction's own list
    var sf = S[FI];
    sf.items = []; sf.seen = {}; sf.all = [];
    P.U.forEach(function(x) { var it = scopeItem(X, x); if (!sf.seen[it.href]) { sf.seen[it.href] = 1; sf.all.push(it); } });
    sf.items = sf.all.slice(0, 24);
    sf.page = 1; sf.more = sf.items.length < sf.all.length; sf.loaded = true; sf.err = ''; sf.loading = false; sf.queued = false; sf.alt = (srcs[FI].alts || []).length;
    // each member's unit matches
    members.forEach(function(m, mi) {
      var s = S[mi], want = keysOf[mi];
      s.items = []; s.seen = {}; s.all = [];
      P.U.forEach(function(x) {
        var sd = scopeSides(X, x.v).mine;
        if (!sd || !sd.sd.some(function(pp) { return (pp[0] || []).some(function(k) { return want.indexOf(kk(k)) >= 0; }); })) return;
        var it = scopeItem(X, x); if (!s.seen[it.href]) { s.seen[it.href] = 1; s.all.push(it); }
      });
      s.items = s.all.slice(0, 24);
      s.page = 1; s.more = s.items.length < s.all.length; s.loaded = true; s.err = ''; s.loading = false; s.queued = false;
    });
    // pairs that teamed most (2 v 2, both on this faction's side) and factions faced most
    var pairs = {}, pairNames = {}, rivals = {};
    P.once.forEach(function(x) {
      var v = x.v, sides = scopeSides(X, v);
      sides.others.forEach(function(f) { rivals[f] = (rivals[f] || 0) + 1; });
      var M = sides.mine;
      if (M && (v.p || []).length === 2 && (v.p[0] || []).length === 2 && (v.p[1] || []).length === 2) {
        var nm = ((v.s || [])[M.i] || []).slice(0, 2);
        if (nm.length === 2) { var k = nm.slice().sort().join(' & '); pairs[k] = (pairs[k] || 0) + 1; pairNames[k] = nm.slice().sort(); }
      }
    });
    var F = {};
    ((data && data.factions) || []).forEach(function(f) { F[f.id] = String(f.name || f.id).replace(/ \(.*\)$/, ''); });
    var topPairs = Object.keys(pairs).sort(function(a, b) { return pairs[b] - pairs[a] || a.localeCompare(b); }).slice(0, 4);
    var topRivals = Object.keys(rivals).filter(function(f) { return F[f]; }).sort(function(a, b) { return rivals[b] - rivals[a] || a.localeCompare(b); }).slice(0, 4);
    var tile = function(href, a, b) { return '<a class="tv-hs" tabindex="0" href="' + esc(absUrl(href)) + '"><span class="tv-hb-1 notranslate" translate="no">' + esc(a) + '</span><span class="tv-hb-3">' + esc(b) + '</span></a>'; };
    var extra = '';
    if (topPairs.length) extra += '<div class="tv-hm-h">' + esc(T('TOP PAIRS', '\u30bf\u30c3\u30b0\u3067\u7d44\u3093\u3060\u56de\u6570')) + '</div><div class="tv-hm-pairs">' + topPairs.map(function(k) {
      return tile('/mypage?tvscope=t&a=' + encodeURIComponent(pairNames[k][0]) + '&b=' + encodeURIComponent(pairNames[k][1]), k, T(pairs[k] + (pairs[k] === 1 ? ' match together' : ' matches together'), pairs[k] + '\u8a66\u5408'));
    }).join('') + '</div>';
    if (topRivals.length) extra += '<div class="tv-hm-h">' + esc(T('RIVAL FACTIONS', '\u5bfe\u6226\u304c\u591a\u3044\u30e6\u30cb\u30c3\u30c8')) + '</div><div class="tv-hm-pairs">' + topRivals.map(function(f) {
      return tile('/mypage?tvscope=f&a=' + encodeURIComponent(fac.id) + '&b=' + encodeURIComponent(f), T('vs ', 'vs ') + F[f], T(rivals[f] + (rivals[f] === 1 ? ' unit match' : ' unit matches'), rivals[f] + '\u8a66\u5408'));
    }).join('') + '</div>';
    // header strip: first unit match and unit matches; the badge under it
    var meta = homeEl.querySelector('.tv-hm-meta');
    if (meta) {
      meta.insertAdjacentHTML('beforeend', metaHtml(T('FIRST UNIT MATCH', '\u521d\u306e\u30e6\u30cb\u30c3\u30c8\u6226'), P.first) + metaHtml(T('UNIT MATCHES', '\u30e6\u30cb\u30c3\u30c8\u6226'), String(P.once.length)));
      // 2.131.0: no STARSCOPE badge under the facts (as the title page's pill)
    }
    var mh = homeEl.querySelector('#tv-hgrid');
    if (mh && mh.previousElementSibling && extra) mh.previousElementSibling.insertAdjacentHTML('beforebegin', extra);
    scopeFilters(X);
    renderHomeGrid();
    if (sel >= 0) renderGrid();
  }
  // 2.131.0: the filter bar (assets/starcards.js window.__tvScopeFilter) over the faction's matches and over a member's:
  // Year, Match type, Championship and Opponent faction, each choice with its count, nothing asked of the site. It takes
  // the place of the old keyword filter bar (which searched the site) on a complete faction history.
  var FBH = null, FBM = null;
  function scopeFilters(X) {
    var SFm = window.__tvScopeFilter;
    if (!SFm || !homeEl) return;
    var F2 = {};
    ((data && data.factions) || []).forEach(function(f) { F2[f.id] = String(f.name || f.id).replace(/ \(.*\)\x24/, ''); });
    var cfg = function(src, home) {
      return {
        kinds: ['yr', 'mt', 'ch', 'op', 'sort'], arrows: !home,
        extra: { op: { label: T('Opponent faction', '\u5bfe\u6226\u30e6\u30cb\u30c3\u30c8'), vals: function(x) { return scopeSides(X, x.v).others.map(function(id) { return F2[id]; }).filter(Boolean); } } },
        onChange: function(list) {
          var i = home ? FI : sel; if (i < 0 && !home) return;
          var s = S[i]; s.all = list; s.items = list.slice(0, 24); s.more = s.items.length < list.length;
          if (home) renderHomeGrid(); else renderGrid();
        },
        onDown: function() { var c0 = home ? hgrid.querySelector('.tv-fc') : grid.firstElementChild; if (c0) focusEl(c0, 'nearest'); },
        onLeft: function() { focusNav(); }
      };
    };
    S.forEach(function(s) { s.base = (s.all || []).slice(); });
    root.classList.add('tv-scope');
    if (!FBH) { var hh = homeEl.querySelector('#tv-hgrid'); if (hh) FBH = SFm.mount(hh.parentNode, hh, S[FI].base, cfg(S[FI], true)); }
    else FBH.items(S[FI].base);
    if (!FBM) { var sc0 = root.querySelector('#tv-fac-scroll'); if (sc0) FBM = SFm.mount(sc0.parentNode, sc0, sel >= 0 ? S[sel].base : [], cfg(null, false)); }
    window.__tvFacScopeBar = true;
    window.__tvFacFocusBar = function() { if (sel >= 0 && FBM) return FBM.focus(); if (sel < 0 && FBH) return FBH.focus(); return false; };
  }
  // On-screen debug (private builds): stays at the bottom of the faction home so it can be photographed.
  function scopeDebug() {
    var on = false; try { on = !!(AndroidHost.debugOn && AndroidHost.debugOn()); } catch (e) { on = false; }
    if (!on || !homeEl) return;
    var el = homeEl.querySelector('.tv-fdbg');
    if (!el) { el = document.createElement('div'); el.className = 'tv-fdbg notranslate'; el.setAttribute('translate', 'no'); homeEl.appendChild(el); }
    el.textContent = 'STARSCOPE \u00b7 ' + fac.id + ' (founded ' + (fac.founded || '?') + ')\n' + SCOPE_WHY;
  }
  function scopeWait(n) {
    var X = window.__tvScopeIdx;
    if (X && X.ready && X.ready()) {
      var P = null;
      try { P = scopePlan(X); } catch (e) { SCOPE_WHY = 'error: ' + e; }
      if (P) { try { scopeApply(X, P); } catch (e) { SCOPE = null; SCOPE_WHY = 'error drawing: ' + e; } }
      scopeDebug();
      return;
    }
    if (n < 120) setTimeout(function() { scopeWait(n + 1); }, 250);
    else { SCOPE_WHY = 'the StarScope list never arrived on this page'; scopeDebug(); }
  }
  // 2.121.3: a newer list can turn this page into a complete faction history after it was drawn the old way.
  window.addEventListener('tvscopelist', function() { if (!SCOPE) scopeWait(0); });

  // ------------------------------------------------------------------ start
  if (HOME) buildHome();
  if (HOME) scopeWait(0);
  markSel();
  // Watchdog for the faction home: if the first load never finished (a slow first visit), try it again; if it finished
  // short, go on to the next spelling. Stops after about 20 seconds or once a screen is filled.
  if (HOME) {
    var wdN = 0;
    var wdT = setInterval(function() {
      wdN++;
      var sw = S[FI];
      if (sw && !sw.loaded && !sw.loading && !sw.queued && !busy && wdN >= 3 && blockedFor() === 0) { sw.err = ''; loadNext(FI, function() { renderHomeGrid(); }); }
      else fillHome();
      if (wdN >= 14 || (sw && sw.items.length >= 12)) clearInterval(wdT);
    }, 1500);
  }
  // The page that was just opened holds one member's first page of results: keep it as that member's saved copy
  // (shown with no request if that member is chosen later). Nothing is drawn or loaded until a member is chosen.
  (function seedQuietly() {
    var src = srcs[seedIdx];
    var c0 = readCache()[src.search];
    if (c0 && c0.items && c0.items.length && Date.now() - c0.t < CACHE_TTL) {
      if (HOME && seedIdx === FI) {
        // saved copy still fresh: no request at all
        var sc = S[FI]; c0.items.forEach(function(it) { if (titleOk(src, it.title) && !sc.seen[it.href]) { sc.seen[it.href] = 1; sc.items.push(it); } });
        sc.page = 1; sc.more = !!c0.more; sc.loaded = true;
        if (!SCOPE) renderHomeGrid();
      }
      return;
    }
    var n = 0;
    (function poll() {
      if (SCOPE) return;   // 2.121.0: the index already filled the page
      var items = [];
      try { items = parseCards(document); } catch (e) {}
      n++;
      if (items.length) {
        var raw = items.length, more0 = items.length >= 12 || hasNext(document);
        if (filtered(src)) items = items.filter(function(it) { return titleOk(src, it.title); });
        var s = { items: items.slice(0, MAX_SAVED), more: more0 };
        writeCache(src.search, s);
        if (HOME && seedIdx === FI) {
          // the page the menu opened IS the faction search: use it, no second request
          var sf = S[FI]; items.forEach(function(it) { if (!sf.seen[it.href]) { sf.seen[it.href] = 1; sf.items.push(it); } });
          sf.page = 1; sf.more = more0; sf.loaded = true;
          renderHomeGrid();
          if (!sf.items.length && sf.more) more(FI);   // nothing on page 1 carried the name: look one page further
        }
      } else if (n <= 8) setTimeout(poll, 300);
      else if (HOME && seedIdx === FI) { setStatus(FI); loadNext(FI, function() { renderHomeGrid(); }); }
    })();
  })();
  var tries = 0;
  var tm = setInterval(function() {
    tries++;
    var ae = document.activeElement;
    if (menuOpen() || inNav(ae) || inGrid(ae) || inHome(ae)) { if (tries > 6) clearInterval(tm); return; }
    focusNav();
    if (tries > 10) clearInterval(tm);
  }, 300);
})();
    """.trimIndent()

    // Recently Watched page: reached from the menu or the home row's View All (the My page address carrying
    // "tvrecent=1"). It takes the viewing history that page already holds and draws it as a full video grid,
    // like My Favorites, instead of the My page layout. No extra request is made.
    private val recentPageJs = """
(function(){
  if (window.__tvRecentPage) return;
  if (location.pathname !== '/mypage' || !/[?&]tvrecent=1/.test(location.search)) return;
  window.__tvRecentPage = true;

  var HISTORY_RE = /viewing history|視聴履歴|閲覧履歴|履歴/i;
  function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
  function T(en, ja) { return isJa() ? ja : en; }
  function esc(t) { return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;'); }
  function menuOpen() { return document.documentElement.classList.contains('tv-sm-open'); }
  function absUrl(u) { try { return new URL(u, location.origin).href; } catch (e) { return u; } }
  function clean(t) {
    return (t || '').replace(/月額見放題/g, '')
      .replace(/Unlimited viewing for a monthly fee/gi, '')
      .replace(/Monthly subscription available/gi, '')
      .replace(/Monthly subscription/gi, '')
      .replace(/(Viewing date|視聴日時|視聴日)\s*[:：]?\s*[0-9.\/\- :]*/gi, '')
      .replace(/\s+/g, ' ').trim();
  }

  // The video cards listed under the "Viewing history" heading of this very page (no extra request).
  function readHistory() {
    var heads = Array.prototype.slice.call(document.querySelectorAll('h1, h2, h3, h4, h5, .ttl-md, .ttl-lg'));
    var hi = -1;
    for (var i = 0; i < heads.length; i++) {
      if (root && root.contains(heads[i])) continue;
      if (HISTORY_RE.test(heads[i].textContent || '')) { hi = i; break; }
    }
    if (hi < 0) return [];
    var head = heads[hi], nextHead = null;
    for (var j = hi + 1; j < heads.length; j++) {
      if (root && root.contains(heads[j])) continue;
      if (!heads[j].closest('.content-list-item, article')) { nextHead = heads[j]; break; }
    }
    var out = [], seen = {};
    Array.prototype.forEach.call(document.querySelectorAll('.content-list-item, article'), function(item) {
      if (root && root.contains(item)) return;
      if (item.closest('.slick-cloned')) return;
      if (!(head.compareDocumentPosition(item) & Node.DOCUMENT_POSITION_FOLLOWING)) return;
      if (nextHead && !(nextHead.compareDocumentPosition(item) & Node.DOCUMENT_POSITION_PRECEDING)) return;
      var link = item.querySelector('a[href*="/contents/"], a[href*="/set/"]');
      if (!link) return;
      var href = absUrl(link.getAttribute('href') || '');
      if (!href || seen[href]) return;
      seen[href] = true;
      var bg = '';
      var th = item.querySelector('[style*="background-image"]');
      if (th) {
        var m = (th.style.backgroundImage || '').match(/url\(['"]?(.*?)['"]?\)/);
        if (m && m[1]) bg = m[1];
      }
      if (!bg) {
        var img = item.querySelector('img');
        if (img) bg = img.getAttribute('data-src') || img.getAttribute('data-lazy') || img.getAttribute('data-original') || img.getAttribute('src') || '';
      }
      if (bg.indexOf('data:') === 0) bg = '';
      if (bg) bg = absUrl(bg);
      var tEl = item.querySelector('h3, h4, .ttl-xs, .content-title, .content-info-box');
      var title = clean(tEl ? tEl.textContent : item.textContent) || 'Stardom World Video';
      out.push({ href: href, title: title, bgUrl: bg });
    });
    return out;
  }

  var st = document.createElement('style');
  st.textContent = [
    '#tv-rp{position:fixed;left:0;top:0;right:0;bottom:0;z-index:99000;background:#0B1118;color:#ffffff;display:flex;flex-direction:column;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-rp, #tv-rp *{word-break:normal !important;overflow-wrap:normal !important;hyphens:none !important;}',
    '#tv-rp-title{flex:0 0 auto;display:flex;align-items:center;gap:18px;padding:22px 40px 12px 40px;font-size:36px;}',
    '#tv-rp-title .tv-rp-bar{flex:0 0 auto;width:12px;height:44px;background:#F4C242;}',
    '#tv-rp-scroll{flex:1 1 auto;min-height:0;overflow-y:auto;padding:14px 40px 60px 40px;scroll-padding-bottom:40px;scrollbar-width:none;}',
    '#tv-rp-scroll::-webkit-scrollbar{display:none;}',
    '#tv-rp-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:24px;}',
    '#tv-rp .tv-rc{display:block;text-decoration:none !important;color:#ffffff !important;border-radius:8px;background:#1a1a1a;outline:none !important;border:3px solid transparent;overflow:hidden;box-sizing:border-box;}',
    '#tv-rp a, #tv-rp a *{opacity:1 !important;filter:none !important;}',
    '#tv-rp a::before, #tv-rp a::after{content:none !important;display:none !important;}',
    '#tv-rp *:focus{outline:none !important;box-shadow:none !important;transform:none !important;}',
    '#tv-rp .tv-rc:focus{outline:3px solid #F4C242 !important;outline-offset:2px !important;box-shadow:0 0 16px rgba(244,194,66,.8) !important;transform:scale(1.03) !important;position:relative;z-index:5;}',
    '#tv-rp .tv-rc-img{width:100%;aspect-ratio:16/9;height:auto;min-height:165px;background:#172029 center/cover no-repeat;}',
    '#tv-rp .tv-rc-t{word-break:normal;overflow-wrap:break-word;padding:12px 14px;color:#fff;font-size:15px;font-weight:bold;display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical;overflow:hidden;text-overflow:ellipsis;line-height:1.45em;min-height:5.8em;max-height:6.2em;box-sizing:border-box;}',
    '#tv-rp-status{padding:40px 6px;font-size:22px;color:#9aa6b4;text-align:center;}'
  ].join('\n');
  (document.head || document.documentElement).appendChild(st);

  var root = document.createElement('div');
  root.id = 'tv-rp';
  root.innerHTML =
    '<div id="tv-rp-title"><span class="tv-rp-bar"></span><span class="notranslate" translate="no">' + esc(T('Recently Watched', '最近視聴した動画')) + '</span></div>' +
    '<div id="tv-rp-scroll"><div id="tv-rp-grid"></div><div id="tv-rp-status">' + esc(T('Loading...', '読み込み中...')) + '</div></div>';
  (document.body || document.documentElement).appendChild(root);
  document.documentElement.style.overflow = 'hidden';
  var grid = root.querySelector('#tv-rp-grid');
  var status = root.querySelector('#tv-rp-status');
  var scroller = root.querySelector('#tv-rp-scroll');

  function cards() { return Array.prototype.slice.call(grid.children); }
  function cols() {
    var c = grid.children;
    if (!c.length) return 1;
    var top = c[0].offsetTop, n = 0;
    while (n < c.length && c[n].offsetTop === top) n++;
    return Math.max(1, n);
  }
  function focusEl(el) {
    if (!el) return;
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
    try { el.scrollIntoView({ block: 'nearest' }); } catch (e) {}
  }

  var shown = false;
  function render(items) {
    shown = true;
    var h = '';
    items.forEach(function(it) {
      h += '<a class="tv-rc" tabindex="0" href="' + esc(it.href) + '"><div class="tv-rc-img" style="' + (it.bgUrl ? 'background-image:url(' + esc(it.bgUrl) + ');' : '') + '"></div><div class="tv-rc-t">' + esc(it.title) + '</div></a>';
    });
    grid.innerHTML = h;
    status.textContent = items.length ? '' : T('No viewing history yet.', '視聴履歴はまだありません。');
    if (items.length) focusEl(grid.firstElementChild);
  }

  // Builds with the private sheet (2.72.0): the list comes from the sheet, not from this page.
  if (window.__tvRecent && window.__tvRecent.on) {
    window.__tvRecent.get(function(list) {
      if (list) { render(list.map(function(x) { return { href: x.href, title: x.title, bgUrl: x.bgUrl }; })); return; }
      if (window.__tvRecent.realPage()) return;
      startDomRead();
    }, 30000);
  } else startDomRead();
  function startDomRead() {
  // The list may be drawn by the page's own script a moment after it loads: wait until it stops growing.
  var tries = 0, lastCount = -1;
  var tm = setInterval(function() {
    tries++;
    var items = [];
    try { items = readHistory(); } catch (e) {}
    if ((items.length && items.length === lastCount) || tries > 24) {
      clearInterval(tm);
      render(items);
      return;
    }
    lastCount = items.length;
  }, 400);
  }

  window.addEventListener('keydown', function(e) {
    if (!document.getElementById('tv-rp') || menuOpen()) return;
    var k = e.keyCode, ae = document.activeElement;
    if (!ae || !ae.classList || !ae.classList.contains('tv-rc')) {
      if (shown && (k === 37 || k === 38 || k === 39 || k === 40) && grid.firstElementChild) {
        e.preventDefault(); e.stopImmediatePropagation();
        focusEl(grid.firstElementChild);
      } else if (k === 37) {
        e.preventDefault(); e.stopImmediatePropagation();
        if (window.__tvOpenMenu) window.__tvOpenMenu();
      }
      return;
    }
    var list = cards(), idx = list.indexOf(ae), n = cols();
    var stop = function() { e.preventDefault(); e.stopImmediatePropagation(); };
    if (k === 37) {
      stop();
      if (idx % n === 0) { if (window.__tvOpenMenu) window.__tvOpenMenu(); } else focusEl(list[idx - 1]);
    } else if (k === 39) {
      stop();
      if (idx < list.length - 1 && (idx + 1) % n !== 0) focusEl(list[idx + 1]);
    } else if (k === 38) {
      stop();
      if (idx - n >= 0) focusEl(list[idx - n]); else scroller.scrollTop = 0;
    } else if (k === 40) {
      stop();
      var row = Math.floor(idx / n), last = Math.floor((list.length - 1) / n);
      if (row < last) focusEl(list[Math.min(idx + n, list.length - 1)]);
    }
  }, true);
})();
    """.trimIndent()

    // Filter bar on search pages (wrestler pages, keyword searches): replaces the site sort row with Sort, Match type,
    // Championship, Competitors and Year drop-downs. Each choice only adds words to the keyword search.
    private val filterBarJs = """
(function(){
  if (window.__tvFilterBar) return;
  // Championships: from assets/championships.json (grouped); entries with a "path" are the site's own category pages.
  var CHG = [];
  try {
    var CHD = (window.AndroidHost && AndroidHost.championshipsJson) ? JSON.parse(AndroidHost.championshipsJson()) : null;
    if (CHD && CHD.groups) CHG = CHD.groups;
  } catch (e) {}
  var CHAMP_PAGES = {};
  if (CHG.length) {
    CHG.forEach(function(g) { (g.items || []).forEach(function(x) { if (x.path) CHAMP_PAGES[x.path] = x.id; }); });
  } else {
    CHAMP_PAGES = { '/contents/category/iwgp': 'iwgp', '/contents/category/world-sd': 'world', '/contents/category/wonder-sd': 'wonder', '/contents/category/high_speed': 'highspeed' };
  }
  var champCat = CHAMP_PAGES[location.pathname.replace(/\/+$/, '')] || '';
  var YM = /^\/contents\/category\/(20[0-9]{2}|_2020)\/?$/.exec(location.pathname);
  var yearCat = YM ? (YM[1] === '_2020' ? '2020' : YM[1]) : '';
  var FAC_MODE = /[?&]tvfaction=/.test(location.search);
  if (location.pathname.indexOf('/contents/search') !== 0 && !champCat && !yearCat) return;
  if (/[?&](tvrecent|tvev|tvcomm|tvera)=/.test(location.search)) return;
  window.__tvFilterBar = true;

  // Every choice just adds words to the site's own keyword search and opens that page: one request per
  // choice, same as opening any list. The lists below are fixed, so opening a drop-down loads nothing.
  // Match types: from assets/match_types.json (grouped, with the title patterns used to tell them apart);
  // each entry is [id, English name, search word, details].
  var MT = [], MTG = [];
  try {
    var MD = (window.AndroidHost && AndroidHost.matchTypesJson) ? JSON.parse(AndroidHost.matchTypesJson()) : null;
    if (MD && MD.groups) {
      MTG = MD.groups;
      MTG.forEach(function(g) { (g.items || []).forEach(function(x) { MT.push([x.id, x.name, x.search, x]); }); });
    }
  } catch (e) {}
  if (!MT.length) {
    MT = [
      ['single', 'Single match', 'Single Match', {}],
      ['tag', 'Tag team', 'Tag Team', {}],
      ['six', '6-person', '6-person', {}],
      ['eight', '8-person', '8-person', {}],
      ['royal', 'Battle royal', 'Battle Royal', {}],
      ['cage', 'Cage match', 'Cage Match', {}]
    ];
    MTG = [{ name: 'Match type', ja: '試合形式', items: MT.map(function(r) { return { id: r[0], name: r[1], ja: r[1] }; }) }];
  }
  function mtName(r) { return isJa() && r[3] && r[3].ja ? r[3].ja : r[1]; }
  var CH = [];
  if (CHG.length) {
    CHG.forEach(function(g) { (g.items || []).forEach(function(x) { CH.push([x.id, x.name, x.search, x]); }); });
  } else {
    CHG = [{ name: 'Championships', ja: '王座', items: [] }];
    [['any', 'Any championship match', 'Championship'], ['artist', 'Artist of Stardom', 'Artist of Stardom'], ['future', 'Future of Stardom', 'Future of Stardom'],
     ['goddess', 'Goddess of Stardom', 'Goddess of Stardom'], ['highspeed', 'High-Speed', 'High-Speed Championship'], ['iwgp', "IWGP Women's", "IWGP Women's"],
     ['newblood', 'NEW BLOOD Tag Team', 'NEW BLOOD'], ['wonder', 'Wonder of Stardom', 'Wonder of Stardom'], ['world', 'World of Stardom', 'World of Stardom'],
     ['other', 'Other title matches', 'Title Match']].forEach(function(r) {
      CH.push([r[0], r[1], r[2], { id: r[0], name: r[1], ja: r[1] }]);
      CHG[0].items.push({ id: r[0], name: r[1], ja: r[1] });
    });
  }
  function chName(r) { return isJa() && r[3] && r[3].ja ? r[3].ja : r[1]; }
  var SH = [], LO = [];
  try {
    var ED = (window.AndroidHost && AndroidHost.eventFiltersJson) ? JSON.parse(AndroidHost.eventFiltersJson()) : null;
    if (ED) {
      SH = (ED.shows || []).map(function(x) { return [x.name, x.name, x.search]; });
      (ED.locations || []).forEach(function(c) {
        LO.push(['c:' + c.name, c.name, c.search, 'city']);
        (c.venues || []).forEach(function(v) { LO.push(['v:' + v.name, v.name, v.search, 'venue']); });
      });
    }
  } catch (e) {}
  var YR = [];
  for (var y = new Date().getFullYear(); y >= 2011; y--) YR.push([String(y), String(y), y + '/']);

  var facs = [];
  try {
    var fd = JSON.parse(AndroidHost.factionsJson());
    facs = ((fd && fd.factions) || []).map(function(f) {
      return { id: f.id, name: f.name, former: !!f.former, members: (f.members || []).slice().sort(function(a, b) { return String(a.name).localeCompare(String(b.name), 'en', { sensitivity: 'base' }); }) };
    }).sort(function(a, b) { return String(a.name).localeCompare(String(b.name), 'en', { sensitivity: 'base' }); });
  } catch (e) {}

  function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
  function T(en, ja) { return isJa() ? ja : en; }
  function qp(name) {
    var m = new RegExp('[?&]' + name + '=([^&]*)').exec(location.search);
    if (!m) return '';
    try { return decodeURIComponent(m[1].replace(/\+/g, ' ')); } catch (e) { return m[1]; }
  }
  var kwNow = '';
  (function() {
    var m = /[?&]q(?:%5B|\[)keyword(?:%5D|\])=([^&]*)/i.exec(location.search);
    if (m) { try { kwNow = decodeURIComponent(m[1].replace(/\+/g, ' ')); } catch (e) { kwNow = m[1]; } }
  })();

  var S = {
    base: (champCat || yearCat || FAC_MODE) ? '' : (location.search.indexOf('tvb=') !== -1 ? qp('tvb') : kwNow),
    mt: qp('tvmt'), ch: champCat || qp('tvch'), co: qp('tvco'), yr: yearCat || qp('tvyr'), sh: qp('tvsh'), lo: qp('tvlo'),
    s: qp('s'), o: qp('o')
  };
  var SORTS = [
    ['', '', 'Newest'],
    ['di_s', 'a', 'Oldest'],
    ['pc', 'd', 'Most played'],
    ['fc', 'd', 'Most favorited']
  ];

  var PW = [];
  try {
    var pwd = (window.AndroidHost && AndroidHost.pastWrestlersJson) ? JSON.parse(AndroidHost.pastWrestlersJson()) : null;
    PW = ((pwd && pwd.past) || []).slice().sort(function(a, b) { return String(a.name).localeCompare(String(b.name), 'en', { sensitivity: 'base' }); });
  } catch (e) {}
  function wrestlerName(search) {
    var low = String(search || '').toLowerCase(), out = '';
    facs.forEach(function(f) { (f.members || []).forEach(function(m) { if (!out && String(m.search).toLowerCase() === low) out = m.name; }); });
    PW.forEach(function(m) { if (!out && String(m.search).toLowerCase() === low) out = m.name; });
    return out;
  }
  function find(list, id) { for (var i = 0; i < list.length; i++) if (list[i][0] === id) return list[i]; return null; }
  // A match type's search words for this wrestler: "factionSearch" gives other words to members of that faction (the
  // STARS faction's name would match every STARS video, so its members search BLUE STARS / RED STARS for 5★STAR GP).
  function mtWords(r, base) {
    var x = r && r[3], fsm = x && x.factionSearch, low = String(base || '').toLowerCase();
    if (fsm && low) {
      for (var i = 0; i < facs.length; i++) {
        var f = facs[i], o = fsm[f.id];
        if (!o || f.former) continue;
        if (f.members.some(function(m) { return String(m.search || m.name).toLowerCase() === low || String(m.name).toLowerCase() === low; })) return { search: o.search || r[2], alts: o.alts || [] };
      }
    }
    return { search: r ? r[2] : '', alts: (x && x.alts) || [] };
  }
  // Private builds: the site's own filters. q[type]=single leaves out sets (whole shows); q[category_id] (one per
  // search) is a belt's title matches (championships.json "category") or else a year (match_types.json siteCategories).
  var CATON = false, YRCAT = {};
  try { CATON = !!(window.AndroidHost && AndroidHost.categoriesOn && AndroidHost.categoriesOn()); } catch (e) { CATON = false; }
  if (CATON) { try { YRCAT = ((JSON.parse(AndroidHost.matchTypesJson()) || {}).siteCategories || {}).years || {}; } catch (e) { YRCAT = {}; } }
  function buildUrl(n, mtWord, chWord) {
    var words = [n.base], cat = '';
    var a = find(MT, n.mt); if (a) words.push(mtWord || mtWords(a, n.base).search);
    var b = find(CH, n.ch);
    if (b && CATON && !chWord && b[3] && b[3].category) cat = String(b[3].category);
    else if (b) words.push(chWord || b[2]);
    if (n.co && n.co !== n.base) words.push(n.co);
    var sh0 = find(SH, n.sh); if (sh0) words.push(sh0[2]);
    var lo0 = find(LO, n.lo); if (lo0) words.push(lo0[2]);
    var c = find(YR, n.yr);
    if (c && CATON && !cat && YRCAT[c[0]]) cat = String(YRCAT[c[0]]);
    else if (c) words.push(c[2]);
    var kw = words.filter(function(w) { return w; }).join(' ');
    if (!kw && !n.s && !cat) return '/';
    var u = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(kw);
    if (cat) u += '&q%5Bcategory_id%5D=' + encodeURIComponent(cat);
    if (CATON) u += '&q%5Btype%5D=single';
    if (n.s) u += '&s=' + encodeURIComponent(n.s) + '&o=' + encodeURIComponent(n.o || 'd');
    u += '&activetab=contents&page=1';
    if (n.mt || n.ch || n.co || n.yr || n.sh || n.lo) u += '&tvb=' + encodeURIComponent(n.base || '');   // (empty = the words in the address are all filters)
    if (n.mt) u += '&tvmt=' + encodeURIComponent(n.mt);
    if (n.ch) u += '&tvch=' + encodeURIComponent(n.ch);
    if (n.co) u += '&tvco=' + encodeURIComponent(n.co);
    if (n.sh) u += '&tvsh=' + encodeURIComponent(n.sh);
    if (n.lo) u += '&tvlo=' + encodeURIComponent(n.lo);
    if (n.yr) u += '&tvyr=' + encodeURIComponent(n.yr);
    return u;
  }
  function go(patch) {
    var n = {};
    Object.keys(S).forEach(function(k) { n[k] = S[k]; });
    Object.keys(patch).forEach(function(k) { n[k] = patch[k]; });
    if (FAC_MODE && window.__tvFacBase) n.base = window.__tvFacBase();
    try { sessionStorage.setItem('tvFbAnchor', openBtn ? 'fb:' + openBtn.getAttribute('data-k') : (sessionStorage.getItem('tvFbAnchorCtl') || '1')); sessionStorage.removeItem('tvFbAnchorCtl'); } catch (e) {}   // the new page opens at the match results, with the control that was used
    location.href = buildUrl(n);
  }
  // for the wrestler page's tabs (wrestler.js): the same addresses the filter bar makes
  window.__tvFbGo = go;
  window.__tvFbState = function() { var n = {}; Object.keys(S).forEach(function(k) { n[k] = S[k]; }); return n; };

  var st = document.createElement('style');
  st.textContent = [
    'html body .box-sort{display:none !important;}',
    '#tv-fb{display:flex;flex-wrap:wrap;align-items:center;gap:12px 10px;margin:6px 0 18px 0;padding:0;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-fb .tv-fbb{box-sizing:border-box;padding:10px 14px;border-radius:10px;border:2px solid rgba(255,255,255,0.45);color:#ffffff;font-size:19px;font-weight:700;line-height:1.2;white-space:nowrap;background:transparent;cursor:pointer;outline:none !important;}',
    '#tv-fb .tv-fbb.tv-on{border-color:#F4C242;color:#F4C242;}',
    '#tv-fb .tv-fbb:focus, #tv-fb .tv-fbb.tv-open{background:#FFB347;border-color:#FFB347;color:#1A1A1A;box-shadow:none !important;}',
    '#tv-fbp{position:fixed;z-index:99100;box-sizing:border-box;padding:12px;border-radius:14px;background:#121922;border:2px solid #2a323c;font-family:Arial,Helvetica,sans-serif;color:#ffffff;max-height:calc(100vh - 40px);overflow-y:auto;scrollbar-width:none;}',
    '#tv-fbp::-webkit-scrollbar{display:none;}',
    '#tv-fbp .tv-fbi{box-sizing:border-box;padding:9px 14px;margin:2px 0;border-radius:8px;border:2px solid transparent;font-size:19px;font-weight:600;color:#c9d2dc;outline:none !important;cursor:pointer;white-space:nowrap;}',
    '#tv-fbp .tv-fbi{break-inside:avoid;}',
    '#tv-fbp.tv-flo .tv-fbi, #tv-fbp.tv-fsh .tv-fbi{white-space:normal;}',
    '#tv-fbp .tv-fblo{column-count:4;column-gap:14px;}',
    '#tv-fbp .tv-fbcity{break-inside:avoid;margin:0 0 10px 0;}',
    '#tv-fbp .tv-fbch{font-weight:700;color:#F4C242;font-size:17px;}',
    '#tv-fbp .tv-fbv{font-size:16px;padding:7px 8px 7px 22px;}',
    '#tv-fac-main #tv-fb{margin:6px 40px 12px 40px;}',
    '#tv-fac.tv-empty #tv-fb{display:none;}',
    '#tv-fbp .tv-fbi.tv-cur{color:#F4C242;}',
    '#tv-fbp .tv-fbi:focus{background:#172029;border-color:#F4C242;color:#ffffff;font-weight:700;box-shadow:none !important;}',
    '#tv-fbp .tv-fbh{padding:4px 6px 6px 6px;font-size:13px;line-height:15px;font-weight:700;letter-spacing:0;color:#F4C242;white-space:nowrap;}',
    '#tv-fbp .tv-fbcols{display:flex;gap:6px;width:max-content;min-width:100%;}',
    '#tv-fbp .tv-fbcol{flex:1 0 auto;}',
    '#tv-fbp .tv-fbtabs{display:flex;gap:10px;margin:8px 0 10px 0;}',
    '#tv-fbp .tv-fbtabs .tv-fbi{font-size:17px;font-weight:700;padding:8px 26px;border-radius:10px;}',
    '#tv-fbp .tv-fbazb .tv-fbi{break-inside:avoid;font-size:15px;padding:6px 8px;white-space:nowrap;}',
    '#tv-fbp .tv-fbcol .tv-fbi{font-size:15px;padding:7px 8px;white-space:nowrap;}',
    '#tv-fbp.tv-co{overflow-x:auto;overflow-y:auto;padding:10px;}',
    '#tv-fbc{display:flex;flex-wrap:wrap;align-items:center;gap:10px 12px;margin:-6px 0 18px 0;padding:0;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-fbc .tv-fbl{font-size:17px;color:#9aa6b4;}',
    '#tv-fbc .tv-fbchip{box-sizing:border-box;padding:7px 14px;border-radius:20px;background:#172029;border:2px solid #3b4656;color:#ffffff;font-size:17px;font-weight:700;white-space:nowrap;outline:none !important;cursor:pointer;}',
    '#tv-fbc .tv-fbchip.tv-base{background:#FFB347;border-color:#FFB347;color:#1A1A1A;cursor:default;}',
    '#tv-fbc .tv-fbchip.tv-clr{background:transparent;border-color:transparent;color:#F4C242;}',
    '#tv-fbc .tv-fbchip:focus{background:#FFB347;border-color:#FFB347;color:#1A1A1A;box-shadow:none !important;}'
  ].join('\n');
  (document.head || document.documentElement).appendChild(st);

  var bar = null, btns = [], lastBtn = 0, panel = null, openBtn = null, prevClose = null;

  function labelFor(kind) {
    var cur, nm;
    if (kind === 'wr') {
      var wn = S.base ? wrestlerName(S.base) : '';
      if (wn) return { text: T('Wrestler', '選手') + ': ' + wn, on: true };
      if (S.base) return { text: T('Search', '検索') + ': ' + S.base, on: true };
      return { text: T('Wrestler', '選手'), on: false };
    }
    if (kind === 'sort') {
      nm = T('Sort', '並び替え');
      for (var i = 0; i < SORTS.length; i++) if (SORTS[i][0] === S.s && (SORTS[i][0] === '' || SORTS[i][1] === (S.o || 'd'))) { cur = SORTS[i]; break; }
      return { text: nm + ': ' + (cur ? T(cur[2], cur[2] === 'Newest' ? '新着順' : cur[2]) : T('Newest', '新着順')), on: !!S.s };
    }
    if (kind === 'mt') { cur = find(MT, S.mt); if (cur) cur = [cur[0], mtName(cur)]; nm = T('Match type', '試合形式'); }
    if (kind === 'ch') { cur = find(CH, S.ch); if (cur) cur = [cur[0], chName(cur)]; nm = T('Championship', '選手権'); }
    if (kind === 'yr') { cur = find(YR, S.yr); nm = T('Year', '年'); }
    if (kind === 'co') { cur = S.co ? [S.co, S.co] : null; nm = T('Competitors', '出場選手'); }
    if (kind === 'sh') { cur = find(SH, S.sh); nm = T('Show', '大会名'); }
    if (kind === 'lo') { cur = find(LO, S.lo); nm = T('Location', '開催地'); }
    return { text: nm + (cur ? ': ' + cur[1] : ''), on: !!cur };
  }

  function mount() {
    if (document.getElementById('tv-fb')) return true;
    var anchor = FAC_MODE ? document.querySelector('#tv-fac-main #tv-fac-scroll') : (document.querySelector('.box-sort') || document.querySelector('.content-list, [class*="content-list"]'));
    if (!anchor || !anchor.parentNode) return false;
    bar = document.createElement('div');
    bar.id = 'tv-fb';
    var kinds = [];
    if (facs.length && !FAC_MODE) kinds.push('wr');
    kinds.push('sort', 'mt', 'ch');
    if (facs.length) kinds.push('co');
    if (SH.length) kinds.push('sh');
    if (LO.length) kinds.push('lo');
    kinds.push('yr');
    btns = [];
    kinds.forEach(function(k) {
      var b = document.createElement('div');
      b.className = 'tv-fbb';
      b.tabIndex = 0;
      b.setAttribute('role', 'button');
      b.setAttribute('data-k', k);
      b.addEventListener('click', function() { openPanel(b); });
      btns.push(b);
      bar.appendChild(b);
    });
    refreshLabels();
    anchor.parentNode.insertBefore(bar, anchor);
    if (FAC_MODE) {
      if (!window.__tvFacScopeBar) window.__tvFacFocusBar = function() { var b0 = btns[Math.min(lastBtn, btns.length - 1)] || btns[0]; if (b0) { b0.focus(); return true; } return false; };   // 2.131.0: not over the faction page's own filter bar
      return true;
    }
    buildChips();
    // After a filter was chosen: the results, not the top of the page. A wrestler page does this itself (wrestler.js,
    // MATCHES header and its tab); here only when no header took it.
    setTimeout(function() {
      var f = ''; try { f = sessionStorage.getItem('tvFbAnchor'); sessionStorage.removeItem('tvFbAnchor'); } catch (e) {}
      if (!f || document.getElementById('tv-wr')) return;
      try { var r = bar.getBoundingClientRect(); window.scrollTo(0, Math.max(0, window.scrollY + r.top - 90)); } catch (e) {}
      var b0 = btns[0]; if (b0) { try { b0.focus({ preventScroll: true }); } catch (e) { b0.focus(); } }
    }, 1500);
    return true;
  }
  var chipBar = null, chips = [];
  function buildChips() {
    var defs = [];
    var a = find(MT, S.mt); if (a) defs.push([mtName(a), { mt: '' }]);
    var b = find(CH, S.ch); if (b) defs.push([chName(b), { ch: '' }]);
    if (S.co) defs.push([T('With ', '対戦: ') + S.co, { co: '' }]);
    var sh1 = find(SH, S.sh); if (sh1) defs.push([sh1[1], { sh: '' }]);
    var lo1 = find(LO, S.lo); if (lo1) defs.push([lo1[1], { lo: '' }]);
    var c = find(YR, S.yr); if (c) defs.push([c[1], { yr: '' }]);
    chips = [];
    var baseName = S.base ? (wrestlerName(S.base) || S.base) : '';
    if (!defs.length && !baseName) return;
    chipBar = document.createElement('div');
    chipBar.id = 'tv-fbc';
    var l = document.createElement('span');
    l.className = 'tv-fbl';
    l.textContent = T('Showing', '絞り込み');
    chipBar.appendChild(l);
    if (baseName) {
      var bc = document.createElement('div');
      bc.className = 'tv-fbchip tv-base';
      bc.textContent = baseName;
      chipBar.appendChild(bc);
    }
    function chip(text, patch, clr) {
      var d = document.createElement('div');
      d.className = 'tv-fbchip' + (clr ? ' tv-clr' : '');
      d.tabIndex = 0;
      d.setAttribute('role', 'button');
      d.textContent = text;
      d._fn = function() { go(patch); };
      d.addEventListener('click', d._fn);
      chips.push(d);
      chipBar.appendChild(d);
    }
    defs.forEach(function(x) { chip(x[0] + ' \u00D7', x[1], false); });
    if (defs.length) chip(T('Clear all', 'すべて解除'), { mt: '', ch: '', co: '', sh: '', lo: '', yr: '' }, true);
    bar.parentNode.insertBefore(chipBar, bar.nextSibling);
    setTimeout(alignBars, 0);
  }
  function refreshLabels() {
    btns.forEach(function(b) {
      var k = b.getAttribute('data-k');
      var l = labelFor(k);
      b.textContent = l.text + ' ▾';
      b.classList.toggle('tv-on', l.on);
    });
  }

  // Room for a drop-down: when the list would not fit below its button (the filter bar low on a long page, such as a
  // wrestler page under Titles Held), the page scrolls so the bar sits near the top of the screen first. Closing
  // with Back scrolls it back. Returns the button's position after any scroll.
  var roomScroll = null;
  function scrollParent(el) {
    for (var e = el.parentElement; e && e !== document.body; e = e.parentElement) {
      var oy = getComputedStyle(e).overflowY;
      if ((oy === 'auto' || oy === 'scroll') && e.scrollHeight > e.clientHeight + 2) return e;
    }
    return null;
  }
  function makeRoom(btn, pnl) {
    var r = btn.getBoundingClientRect(), vh = window.innerHeight;
    var need = Math.min(pnl.scrollHeight || pnl.offsetHeight || 0, Math.round(vh * 0.7)), below = vh - r.bottom - 22;
    if (need <= below || r.top < 110) return r;
    var top = Math.max(90, vh - need - r.height - 30), delta = r.top - top, sp = scrollParent(btn);
    if (delta <= 0) return r;
    if (!roomScroll) roomScroll = sp ? { el: sp, y: sp.scrollTop } : { el: null, y: window.scrollY };   // switching drop-downs keeps the first place
    if (sp) sp.scrollTop += delta; else window.scrollTo(0, window.scrollY + delta);
    return btn.getBoundingClientRect();
  }
  function giveBackRoom() {
    var rs = roomScroll; roomScroll = null;
    if (!rs) return;
    try { if (rs.el) rs.el.scrollTop = rs.y; else window.scrollTo(0, rs.y); } catch (e) {}
  }

  function closePanel(refocus) {
    if (panel && panel.parentNode) panel.parentNode.removeChild(panel);
    panel = null;
    if (refocus) giveBackRoom();
    if (openBtn) openBtn.classList.remove('tv-open');
    var b = openBtn; openBtn = null;
    if (prevClose) { window.__tvMenuClose = prevClose; prevClose = null; }
    try { if (window.AndroidHost && AndroidHost.setSideMenuOpen) AndroidHost.setSideMenuOpen(false); } catch (e) {}
    if (refocus && b) { try { b.focus(); } catch (e) {} }
  }

  function item(text, cur, fn) {
    var d = document.createElement('div');
    d.className = 'tv-fbi' + (cur ? ' tv-cur' : '');
    d.tabIndex = -1;
    d.textContent = text;
    d.addEventListener('click', fn);
    d._fn = fn;
    return d;
  }

  function openPanel(btn) {
    if (panel) closePanel(false);
    var k = btn.getAttribute('data-k');
    panel = document.createElement('div');
    panel.id = 'tv-fbp';
    var all = T('All', 'すべて');
    var first = null;
    function list(rows, curId, key) {
      var a = item(all, !curId, function() { var p = {}; p[key] = ''; go(p); });
      panel.appendChild(a);
      rows.forEach(function(r) {
        var it = item(r[1], r[0] === curId, function() { var p = {}; p[key] = r[0]; go(p); });
        panel.appendChild(it);
        if (r[0] === curId) first = it;
      });
      if (!first) first = a;
    }
    if (k === 'sort') {
      SORTS.forEach(function(r) {
        var cur = (r[0] === S.s) && (r[0] === '' || r[1] === (S.o || 'd'));
        var it = item(r[2], cur, function() { go({ s: r[0], o: r[1] }); });
        panel.appendChild(it);
        if (cur) first = it; else if (!first) first = it;
      });
    } else if (k === 'sh') {
      panel.className = 'tv-fsh';
      panel.style.columnCount = 3; panel.style.columnGap = '10px';
      list(SH, S.sh, 'sh');
    } else if (k === 'lo') {
      panel.className = 'tv-flo';
      first = item(T('All locations', 'すべての開催地'), !S.lo, function() { go({ lo: '' }); });
      panel.appendChild(first);
      var lcols = document.createElement('div');
      lcols.className = 'tv-fblo';
      var lblock = null;
      LO.forEach(function(r) {
        var it = item(r[1], r[0] === S.lo, function() { go({ lo: r[0] }); });
        if (r[3] === 'city') { lblock = document.createElement('div'); lblock.className = 'tv-fbcity'; it.classList.add('tv-fbch'); lcols.appendChild(lblock); }
        else it.classList.add('tv-fbv');
        if (lblock) lblock.appendChild(it);
        if (r[0] === S.lo) first = it;
      });
      panel.appendChild(lcols);
    } else if (k === 'mt') {
      panel.className = 'tv-co tv-fmt';
      var mtTop = item(T('All match types', 'すべての試合形式'), !S.mt, function() { go({ mt: '' }); });
      panel.appendChild(mtTop);
      first = mtTop;
      var mcols = document.createElement('div');
      mcols.className = 'tv-fbcols';
      MTG.forEach(function(g) {
        var col = document.createElement('div');
        col.className = 'tv-fbcol';
        var h = document.createElement('div');
        h.className = 'tv-fbh';
        h.textContent = String(isJa() && g.ja ? g.ja : g.name).toUpperCase();
        col.appendChild(h);
        (g.items || []).forEach(function(x) {
          var it = item(isJa() && x.ja ? x.ja : x.name, x.id === S.mt, function() { go({ mt: x.id }); });
          col.appendChild(it);
          if (x.id === S.mt) first = it;
        });
        mcols.appendChild(col);
      });
      panel.appendChild(mcols);
    }
    else if (k === 'ch') {
      panel.className = 'tv-co tv-fmt';
      var chTop = item(T('All championships', 'すべての王座'), !S.ch, function() { go({ ch: '' }); });
      panel.appendChild(chTop);
      first = chTop;
      var ccols = document.createElement('div');
      ccols.className = 'tv-fbcols';
      CHG.forEach(function(g) {
        var col = document.createElement('div');
        col.className = 'tv-fbcol';
        var h = document.createElement('div');
        h.className = 'tv-fbh';
        h.textContent = String(isJa() && g.ja ? g.ja : g.name).toUpperCase();
        col.appendChild(h);
        (g.items || []).forEach(function(x) {
          var it = item(isJa() && x.ja ? x.ja : x.name, x.id === S.ch, function() { go({ ch: x.id }); });
          col.appendChild(it);
          if (x.id === S.ch) first = it;
        });
        ccols.appendChild(col);
      });
      panel.appendChild(ccols);
    }
    else if (k === 'yr') {
      panel.style.columnCount = 2;
      list(YR, S.yr, 'yr');
    } else if (k === 'co' || k === 'wr') {
      panel.className = 'tv-co';
      var isWr = k === 'wr';
      var top = isWr
        ? item(T('Any wrestler', 'すべての選手'), !S.base, function() { go({ base: '' }); })
        : item(T('All competitors', 'すべての選手'), !S.co, function() { go({ co: '' }); });
      panel.appendChild(top);
      first = top;
      // Alphabetical, like the Wrestlers menu: current wrestlers (everyone in a current faction) and past wrestlers
      // (the past list plus the members of former factions who are not current).
      var curNames = {}, CUR = [], PST = [];
      facs.forEach(function(f) {
        if (f.former) return;
        (f.members || []).forEach(function(m) { var kk = String(m.name).toLowerCase(); if (!curNames[kk]) { curNames[kk] = 1; CUR.push(m); } });
      });
      var pastSeen = {};
      PW.forEach(function(m) { var kk = String(m.name).toLowerCase(); if (!curNames[kk] && !pastSeen[kk]) { pastSeen[kk] = 1; PST.push(m); } });
      facs.forEach(function(f) {
        if (!f.former) return;
        (f.members || []).forEach(function(m) { var kk = String(m.name).toLowerCase(); if (!curNames[kk] && !pastSeen[kk]) { pastSeen[kk] = 1; PST.push(m); } });
      });
      function byName(x, y) { return String(x.name).localeCompare(String(y.name), 'en', { sensitivity: 'base' }); }
      CUR.sort(byName); PST.sort(byName);
      // Two tabs: CURRENT (the one shown first) and PAST. Focusing a tab shows its list.
      var tabsEl = document.createElement('div');
      tabsEl.className = 'tv-fbtabs';
      var tabEls = [], bodies = [];
      function showTab(ti) {
        bodies.forEach(function(bd, i) { bd.style.display = i === ti ? '' : 'none'; });
        tabEls.forEach(function(t, i) { t.classList.toggle('tv-cur', i === ti); });
      }
      [[T('CURRENT', '現役'), CUR, 5], [T('PAST', '元所属'), PST, 4]].forEach(function(td, ti) {
        if (!td[1].length) return;
        var tb = item(td[0], false, function() { showTab(ti); });
        tb.classList.add('tv-fbtab');
        tb.addEventListener('focus', function() { showTab(ti); });
        tabsEl.appendChild(tb); tabEls.push(tb);
        var body = document.createElement('div');
        body.className = 'tv-fbazb';
        body.style.columnCount = String(td[2]); body.style.columnGap = '8px';
        td[1].forEach(function(m) {
          var curM = isWr ? String(S.base).toLowerCase() === String(m.search).toLowerCase() : S.co === m.search;
          var it = item(m.name, curM, function() {
            if (isWr) go({ base: m.search, co: S.co === m.search ? '' : S.co });
            else go({ co: m.search });
          });
          body.appendChild(it);
          if (curM) first = it;
        });
        bodies.push(body);
      });
      var startTab = 0;
      bodies.forEach(function(bd, i) { if (first && first.parentNode === bd) startTab = i; });
      showTab(startTab);
      panel.appendChild(tabsEl);
      var cols = document.createElement('div');
      bodies.forEach(function(bd) { cols.appendChild(bd); });
      panel.appendChild(cols);
    }
    document.body.appendChild(panel);
    var r = makeRoom(btn, panel);
    panel.style.top = Math.max(10, r.bottom + 8) + 'px';
    if (k === 'co' || k === 'wr' || k === 'lo' || k === 'mt' || k === 'ch') { panel.style.left = '30px'; panel.style.right = '30px'; }
    if (k === 'co' || k === 'wr') { panel.style.maxHeight = Math.max(200, window.innerHeight - (r.bottom + 8) - 14) + 'px'; panel.style.overflowY = 'auto'; }   // never run off the bottom of the screen
    else if (k === 'sh') { panel.style.left = Math.max(10, Math.min(r.left, window.innerWidth - 900)) + 'px'; panel.style.width = '880px'; }
    else if (k === 'yr') { panel.style.left = Math.max(10, Math.min(r.left, window.innerWidth - 480)) + 'px'; panel.style.width = '440px'; }
    else if (k === 'lo') { panel.style.maxHeight = Math.max(200, window.innerHeight - (r.bottom + 8) - 14) + 'px'; panel.style.overflowY = 'auto'; }   // full width (set above), never off the bottom
    else panel.style.left = Math.max(10, Math.min(r.left, window.innerWidth - 400)) + 'px';
    btn.classList.add('tv-open');
    openBtn = btn;
    prevClose = window.__tvMenuClose || null;
    window.__tvMenuClose = function() { closePanel(true); return true; };
    try { if (window.AndroidHost && AndroidHost.setSideMenuOpen) AndroidHost.setSideMenuOpen(true); } catch (e) {}
    if (first) { try { first.focus(); } catch (e) {} }
  }

  function panelItems() { return Array.prototype.slice.call(panel.querySelectorAll('.tv-fbi')).filter(function(e) { return e.offsetParent !== null; }); }
  function move(dir) {
    var cur = document.activeElement;
    var items = panelItems();
    if (items.indexOf(cur) === -1) { if (items[0]) items[0].focus(); return; }
    // The All row (the first item) goes straight down to the open tab.
    if (dir === 'down' && cur === panel.querySelector('.tv-fbi') && panel.querySelector('.tv-fbtab.tv-cur')) { panel.querySelector('.tv-fbtab.tv-cur').focus(); return; }
    var cr = cur.getBoundingClientRect();
    var cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
    var best = null, bs = 1e9;
    items.forEach(function(it) {
      if (it === cur) return;
      var r = it.getBoundingClientRect();
      var x = r.left + r.width / 2, y = r.top + r.height / 2;
      var dx = x - cx, dy = y - cy, prim, orth;
      if (dir === 'down') { if (dy <= 4) return; prim = dy; orth = Math.abs(dx); }
      else if (dir === 'up') { if (dy >= -4) return; prim = -dy; orth = Math.abs(dx); }
      else if (dir === 'right') { if (dx <= 4) return; prim = dx; orth = Math.abs(dy); }
      else { if (dx >= -4) return; prim = -dx; orth = Math.abs(dy); }
      var sc = prim + orth * 2;
      if (sc < bs) { bs = sc; best = it; }
    });
    // Coming from the list or the All row, land on the tab that is open, not on whichever tab sits nearest.
    if (best && !cur.classList.contains('tv-fbtab') && (best.classList.contains('tv-fbtab') || (dir === 'up' && cur.parentNode.classList.contains('tv-fbazb') && !best.parentNode.classList.contains('tv-fbazb')))) {
      var openTab = panel.querySelector('.tv-fbtab.tv-cur'); if (openTab) best = openTab;
    }
    if (best) { best.focus(); try { best.scrollIntoView({ block: 'nearest' }); } catch (e) {} }
  }

  function stop(e) { e.preventDefault(); e.stopImmediatePropagation(); }
  function cardAbove(a) {
    var r = a.getBoundingClientRect();
    var list = document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href*="/contents/"]');
    for (var i = 0; i < list.length; i++) {
      var q = list[i].getBoundingClientRect();
      if (q.width > 0 && q.height > 0 && q.top < r.top - 10) return true;
    }
    return false;
  }
  function cardBelow(a) {
    var r = a.getBoundingClientRect();
    var list = document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href*="/contents/"]');
    for (var i = 0; i < list.length; i++) { var q = list[i].getBoundingClientRect(); if (q.width > 0 && q.height > 0 && q.top > r.bottom - 10) return true; }
    return false;
  }
  // "Back to top" after the last video (private builds): OK goes to the top and the first tab or filter button.
  function topTile() {
    if (!CATON || FAC_MODE) return null;
    var list = document.querySelector('.content-list, [class*="content-list"]');
    if (!list || !list.parentNode) return null;
    var t = document.getElementById('tv-fb-top');
    if (!t) {
      t = document.createElement('div'); t.id = 'tv-fb-top'; t.tabIndex = 0; t.setAttribute('role', 'button');
      t.className = 'notranslate'; t.setAttribute('translate', 'no');
      t.textContent = T('Back to top', 'トップへ戻る') + ' \u2191';
      t.style.cssText = 'display:flex;align-items:center;justify-content:center;width:max-content;height:44px;padding:0 18px;margin:18px auto 30px auto;border-radius:10px;border:2px solid #2A323C;background:#161F2A;color:#fff;font:700 17px Arial,Helvetica,sans-serif;cursor:pointer;';
      t.addEventListener('focus', function() { t.style.borderColor = '#F4C242'; });
      t.addEventListener('blur', function() { t.style.borderColor = '#2A323C'; });
      t.addEventListener('click', goTop);
    }
    var last = document.getElementById('tv-alt-list') || list;   // after the extra searches' grid when there is one
    if (t.previousSibling !== last) last.parentNode.insertBefore(t, last.nextSibling);
    var shown = 0;
    document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href*="/contents/"]').forEach(function(x) { var q = x.getBoundingClientRect(); if (q.width > 0 && q.height > 0) shown++; });
    t.style.display = shown > 4 ? 'flex' : 'none';   // only worth it past one row
    return shown > 4 ? t : null;
  }
  function goTop() {
    try { window.scrollTo({ top: 0, behavior: 'smooth' }); } catch (e) { window.scrollTo(0, 0); }
    if (window.__tvWrTabFocus && window.__tvWrTabFocus()) return;
    var b0 = btns[0]; if (b0) { try { b0.focus({ preventScroll: true }); } catch (e) { b0.focus(); } }
  }
  if (CATON && !FAC_MODE) setInterval(function() { try { topTile(); } catch (e) {} }, 1500);
  function firstCard() {
    var list = document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href*="/contents/"]');
    for (var i = 0; i < list.length; i++) {
      var q = list[i].getBoundingClientRect();
      if (q.width > 0 && q.height > 0) return list[i];
    }
    return null;
  }

  window.addEventListener('keydown', function(e) {
    var k = e.keyCode;
    var menuOpen = document.documentElement.classList.contains('tv-sm-open');
    if (menuOpen) return;
    if (panel) {
      if (k === 38) { stop(e); move('up'); }
      else if (k === 40) { stop(e); move('down'); }
      else if (k === 37) { stop(e); move('left'); }
      else if (k === 39) { stop(e); move('right'); }
      else if (k === 13 || k === 23) {
        var a = document.activeElement;
        if (a && a._fn) { stop(e); a._fn(); }
      } else if (k === 27) { stop(e); closePanel(true); }
      return;
    }
    var ae = document.activeElement;
    if (!ae) return;
    var bi = btns.indexOf(ae);
    if (bi !== -1) {
      lastBtn = bi;
      if (k === 39) { stop(e); if (bi < btns.length - 1) btns[bi + 1].focus(); }
      else if (k === 37) { if (bi > 0) { stop(e); btns[bi - 1].focus(); } else if (FAC_MODE && window.__tvFacFocusNav) { stop(e); window.__tvFacFocusNav(); } }   // at the first button Left opens the menu as usual
      else if (k === 40) { var c = FAC_MODE ? document.querySelector('#tv-fac-grid .tv-fc') : (chips.length ? chips[0] : firstCard()); if (c) { stop(e); c.focus(); try { c.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {} } }
      else if (k === 13 || k === 23) { stop(e); openPanel(ae); }
      return;
    }
    var ci = chips.indexOf(ae);
    if (ci !== -1) {
      if (k === 39) { stop(e); if (ci < chips.length - 1) chips[ci + 1].focus(); }
      else if (k === 37) { if (ci > 0) { stop(e); chips[ci - 1].focus(); } }
      else if (k === 38) { stop(e); var ub = btns[Math.min(lastBtn, btns.length - 1)] || btns[0]; if (ub) ub.focus(); }
      else if (k === 40) { var fc = firstCard(); if (fc) { stop(e); fc.focus(); try { fc.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {} } }
      else if (k === 13 || k === 23) { stop(e); if (ae._fn) ae._fn(); }
      return;
    }
    if (ae.id === 'tv-fb-top') {
      if (k === 13 || k === 23) { stop(e); goTop(); return; }
      if (k === 38) { stop(e); var lc = null; document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href*="/contents/"]').forEach(function(x) { var q = x.getBoundingClientRect(); if (q.width > 0 && q.height > 0) lc = x; }); if (lc) lc.focus(); return; }
      if (k === 40) { stop(e); return; }
    }
    // Down from the last row when every page is in: the Back to top button
    if (k === 40 && CATON && ae.tagName === 'A' && ae.closest && ae.closest('.content-list, [class*="content-list"]') && !cardBelow(ae) && !document.querySelector('a[rel="next"], .pagination a.next, a.page-link[rel="next"]')) {
      var tt0 = topTile(); if (tt0) { stop(e); tt0.focus(); try { tt0.scrollIntoView({ block: 'center' }); } catch (x) {} return; }
    }
    if (k === 38 && bar && ae.tagName === 'A' && ae.closest && ae.closest('.content-list, [class*="content-list"]') && !cardAbove(ae)) {
      stop(e);
      if (!bar.offsetParent && window.__tvWrTabFocus) { window.__tvWrTabFocus(); return; }   // bar hidden behind More: the tabs
      var tb = chips.length ? chips[0] : (btns[Math.min(lastBtn, btns.length - 1)] || btns[0]);
      if (tb) { tb.focus(); try { tb.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {} }
    }
  }, true);

  // Line the bar and the chip row up with the left edge of the first thumbnail.
  function alignBars() {
    if (FAC_MODE) return;
    try {
      // the first card that is showing (a card the category filter hid has no position)
      var card = null;
      Array.prototype.some.call(document.querySelectorAll('.content-list-item'), function(c) { if (c.offsetParent && !c.hasAttribute('data-tv-mt-out')) { card = c; return true; } return false; });
      if (!card) return;
      var t = card.querySelector('.tv-thumbnail-link') || card.querySelector('img') || card;
      var target = t.getBoundingClientRect().left;
      ['tv-fb', 'tv-fbc'].forEach(function(id) {
        var el = document.getElementById(id);
        // a bar hidden behind the category tabs' More has no position either: measuring it gave it (and the wrestler
        // header, which copies its margin) the card's whole distance from the screen edge, so the header sat to the
        // right of the videos (2.45.1)
        if (!el || !el.offsetParent) return;
        el.style.marginLeft = '0px';
        el.style.marginLeft = (target - el.getBoundingClientRect().left) + 'px';
      });
    } catch (e) {}
  }
  window.addEventListener('resize', alignBars);
  [300, 900, 2000, 4000, 7000].forEach(function(ms) { setTimeout(alignBars, ms); });

  // ---- match types that share words (4-Way Battle / Tag / Trios ...): the site's search finds the common words,
  // so the results are narrowed here by the titles. Titles that do not fit are taken out of the list, including
  // pages added later by scrolling. Other spellings (5Way, Five Way, 8-man ...) are searched once each, one request
  // after the other, and the matching videos are added to the list.
  var MTR = null, ALTS = [];
  (function() {
    var e = S.mt ? find(MT, S.mt) : null, c = S.ch ? find(CH, S.ch) : null;
    var all = [], none = [];
    try {
      [e, c].forEach(function(r) {
        var d = r && r[3];
        if (!d) return;
        (d.all || []).forEach(function(x) { all.push(new RegExp(x, 'i')); });
        (d.none || []).forEach(function(x) { none.push(new RegExp(x, 'i')); });
      });
    } catch (err) { all = []; none = []; }
    if (e) mtWords(e, S.base).alts.forEach(function(w) { ALTS.push({ mt: w }); });
    if (c && c[3] && c[3].alts) c[3].alts.forEach(function(w) { ALTS.push({ ch: w }); });
    if (all.length || none.length || ALTS.length) MTR = { all: all, none: none };
  })();
  function mtFits(title) {
    if (!MTR) return true;
    var t = String(title || '').replace(/[\uff01-\uff5e]/g, function(c) { return String.fromCharCode(c.charCodeAt(0) - 0xfee0); });   // ４ＷＡＹ reads as 4WAY
    if (!t.replace(/\s+/g, '')) return true;   // no title to judge by: keep it
    for (var i = 0; i < MTR.all.length; i++) if (!MTR.all[i].test(t)) return false;
    for (var j = 0; j < MTR.none.length; j++) if (MTR.none[j].test(t)) return false;
    return true;
  }
  function itemTitle(el) {
    var t = el.querySelector('h3, h4, .ttl-xs, .content-title, .content-info-box');
    return (t ? t.textContent : el.textContent) || '';
  }
  function idOf(el) {
    var a = el.querySelector('a[href*="/contents/"], a[href*="/set/"]');
    var m = a && /(?:contents|set)\/(\d+)/.exec(a.getAttribute('href') || '');
    return m ? m[1] : '';
  }
  // Titles & tournaments categories (private builds): what was kept and left out goes on screen under the filter bar and
  // to the private sheet's debug tab (dbg_put), so the rules can be checked without photos.
  var CAT = null;
  // Requests to the site's search made on this page (the page itself not counted), so it's visible that nothing loops.
  var REQ = { n: 0 };
  try {
    if (!window.__tvFetchCounted) {
      window.__tvFetchCounted = true;
      var of = window.fetch;
      window.fetch = function(u) { try { if (/\/contents\/search/.test(String(u && u.url || u))) { window.__tvSearchReqs = (window.__tvSearchReqs || 0) + 1; } } catch (e) {} return of.apply(this, arguments); };
    }
  } catch (e) {}
  try { var cx = find(MT, S.mt); if (cx && cx[3] && cx[3].pages && window.AndroidHost && AndroidHost.categoriesOn && AndroidHost.categoriesOn()) CAT = { id: cx[0], kept: [], dropped: [], alts: [], words: mtWords(cx, S.base) }; } catch (e) { CAT = null; }
  function catLog(title, kept, from) { if (CAT) (kept ? CAT.kept : CAT.dropped).push((from ? '[' + from + '] ' : '') + String(title).replace(/\s+/g, ' ').trim().slice(0, 140)); }
  function catPaint() {
    if (!CAT) return;
    // below the video grid (after the extra searches' grid and Back to top), so it never sits between the filters and
    // the videos; moved there again whenever the list grows
    var box = document.getElementById('tv-catdbg');
    var list = document.querySelector('.content-list, [class*="content-list"]');
    if (!list || !list.parentNode) return;
    if (!box) {
      box = document.createElement('div'); box.id = 'tv-catdbg'; box.className = 'notranslate'; box.setAttribute('translate', 'no');
      box.style.cssText = 'margin:14px 0 30px 0;padding:10px 14px;background:#0F151C;border:2px solid #2A323C;border-radius:10px;font:13px/1.5 Arial,Helvetica,sans-serif;color:#9AA6B4;white-space:pre-wrap;';
    }
    var after = document.getElementById('tv-fb-top') || document.getElementById('tv-alt-list') || list;
    if (box.previousSibling !== after) after.parentNode.insertBefore(box, after.nextSibling);
    var rec = window.__tvWrRecord || [], seen = {};
    CAT.kept.forEach(function(t) { var m = /(\d{4})[\/.\-](\d{1,2})[\/.\-](\d{1,2})/.exec(t); if (m) seen[m[1] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[3]).slice(-2)] = 1; });
    var lines = ['Category ' + CAT.id + ' · search: ' + S.base + ' ' + CAT.words.search + (CAT.words.alts.length ? ' · then: ' + CAT.words.alts.join(', ') : ''),
      'Site searches on this page: ' + (window.__tvSearchReqs || 0) + ' · Kept ' + CAT.kept.length + ' · left out ' + CAT.dropped.length + (CAT.alts.length ? ' · ' + CAT.alts.join(' · ') : '') + (CAT.sent ? ' · ' + CAT.sent : '')];
    if (CAT.id === 'champ' && rec.length) {
      var miss = rec.filter(function(x) { return !seen[x.d]; });
      lines.push('Title matches on record: ' + rec.length + ' · on this page: ' + (rec.length - miss.length) + (miss.length ? ' · not here: ' + miss.slice(0, 10).map(function(x) { return x.d + ' ' + x.belt; }).join(', ') + (miss.length > 10 ? ' …' : '') : ''));
    }
    if (CAT.dropped.length) lines.push('Left out: ' + CAT.dropped.slice(0, 8).join(' | ') + (CAT.dropped.length > 8 ? ' …' : ''));
    box.textContent = lines.join('\n');
  }
  function catSend() {
    if (!CAT || CAT.sentOnce) return;
    CAT.sentOnce = true;
    try {
      if (!(window.AndroidHost && AndroidHost.teamSync && AndroidHost.favSyncOn && AndroidHost.favSyncOn())) { CAT.sent = 'sheet: not set up in this build'; catPaint(); return; }
      var id = 'cat' + Date.now();
      var prev = window.__tvTeamSyncReply;
      window.__tvTeamSyncReply = function(rid, text) {
        if (rid !== id) { if (prev) prev(rid, text); return; }
        window.__tvTeamSyncReply = prev;
        var r = null; try { r = JSON.parse(text); } catch (e) {}
        CAT.sent = r && r.ok ? 'sent to the sheet' : 'sheet: ' + ((r && r.error) || 'no reply') + ((r && r.error) === 'bad action' ? ' (publish the updated Apps Script)' : '');
        catPaint();
      };
      AndroidHost.teamSync(id, JSON.stringify({ action: 'dbg_put', team: '', page: 'wrestler', subject: S.base, tab: CAT.id, url: location.pathname + location.search,
        record: { words: CAT.words, kept: CAT.kept, dropped: CAT.dropped, alts: CAT.alts, onRecord: (window.__tvWrRecord || []).length } }));
    } catch (e) { CAT.sent = 'sheet: ' + e; catPaint(); }
  }
  // the checks run in every build; the panel and the sheet only in private builds
  var CAT_DBG = false; try { CAT_DBG = !!(window.AndroidHost && AndroidHost.debugOn && AndroidHost.debugOn()); } catch (e) { CAT_DBG = false; }
  if (CAT && CAT_DBG) { CAT.sent = 'sheet: sending after the searches'; setInterval(catPaint, 1500); setTimeout(catSend, 3000 + ALTS.length * 4000); }
  // Private builds, wrestler category tabs: the site's search also returns videos the wrestler isn't in. A card dated
  // before their debut goes (undated: by the upload time in its picture's address), and a Championship tab card must
  // pass the wrestler page's title-record check (wrestler.js). '' keeps the card, else the reason.
  var WHO_T0 = Date.now();
  function cardDate(t) {
    t = String(t || '').replace(/[\uff10-\uff19]/g, function(c) { return String.fromCharCode(c.charCodeAt(0) - 0xfee0); });
    var m = /(\d{4})[\/.\-](\d{1,2})[\/.\-](\d{1,2})/.exec(t);
    if (m) return m[1] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[3]).slice(-2);
    m = /(?:^|\D)(\d{1,2})\.(\d{1,2})\.(\d{4})(?:\D|$)/.exec(t);
    return m ? m[3] + '-' + ('0' + m[1]).slice(-2) + '-' + ('0' + m[2]).slice(-2) : '';
  }
  // The thumbnail can be an inline style, a style the site's script sets later (computed), or an <img> (lazy or not).
  function uploadDate(el) {
    var src = '';
    try {
      Array.prototype.forEach.call(el.querySelectorAll('.content-thumbnail-box-inner, .content-thumbnail-box, .content-thumbnail, [style*="background-image"]'), function(b) {
        src += ' ' + (b.getAttribute('style') || '') + ' ' + (b.style.backgroundImage || '');
        try { src += ' ' + (getComputedStyle(b).backgroundImage || ''); } catch (e) {}
      });
      Array.prototype.forEach.call(el.querySelectorAll('img'), function(im) {
        src += ' ' + ['src', 'data-src', 'data-lazy', 'data-original', 'srcset', 'data-srcset'].map(function(a) { return im.getAttribute(a) || ''; }).join(' ') + ' ' + (im.currentSrc || '');
      });
    } catch (e) {}
    var m = /[?&]ts=(\d{9,11})/.exec(src);
    return m ? new Date(+m[1] * 1000).toISOString().slice(0, 10) : '';
  }
  function whoCheck(el, t) {
    if (!CAT) return '';
    var d = cardDate(t), deb = window.__tvWrDebut || '';
    if (deb) {
      if (d && d < deb) return 'before their debut';
      var yr = d ? null : /(?:^|[^\d])(20\d\d)(?:[^\d]|$)/.exec(t);   // "5★STAR GP 2022": the whole year is before it
      if (yr && yr[1] + '-12-31' < deb) return 'before their debut';
      var up = d ? '' : uploadDate(el);
      if (up && up < deb) return 'uploaded before their debut';
      if (!d && !up) el.__tvNoUp = 1;   // logged as kept with "[no upload date]", so the sheet shows when this can't work
    }
    if (CAT.id === 'champ' && window.__tvWrCheck) { var r = ''; try { r = window.__tvWrCheck(t, d, d ? '' : uploadDate(el)); } catch (e) { r = ''; } if (r) return r; }
    return '';
  }
  function narrowList() {
    if (!MTR) return;
    // wait (at most 3 s) for the wrestler page's record, so no card is judged without it (wrestler.js can start after
  // this script; 2.44.4 judged the first page before it had, so nothing on it was checked)
    if (CAT && !window.__tvWrReady && Date.now() - WHO_T0 < 3000) return;
    // Cards come as .content-list-item, or as bare <article> cards in pages added by the progressive loader.
    var list = document.querySelectorAll('.content-list-item, [class*="content-list"] article, #result article');
    Array.prototype.forEach.call(list, function(el) {
      if (el.__tvMt || el.closest('#tv-fac')) return;
      if (el.tagName === 'ARTICLE' && el.parentNode && el.parentNode.closest('.content-list-item')) return;   // judged with its card
      // The site's pager adds a card first and fills its title a moment later: judge it only once the title is there.
      var tt = itemTitle(el);
      if (!tt.replace(/\s+/g, '')) return;
      // undated card on a page with a debut date: give its thumbnail up to 2.5 s to arrive (the upload date is in its
      // address) before judging it
      if (CAT && window.__tvWrDebut && !cardDate(tt) && !uploadDate(el)) {
        if (!el.__tvSeen) el.__tvSeen = Date.now();
        if (Date.now() - el.__tvSeen < 2500) { setTimeout(narrowList, 500); return; }
      }
      el.__tvMt = 1;
      var fit = mtFits(tt), why = fit ? whoCheck(el, tt) : '';
      if (why) fit = false;
      if (!el.__tvMtLogged) { el.__tvMtLogged = 1; catLog(why ? '[' + why + '] ' + tt : (el.__tvNoUp ? '[no upload date] ' : '') + tt, fit, ''); }
      if (fit) { el.setAttribute('data-tv-mt-in', '1'); return; }
      if (!el.parentNode) return;
      // Hidden, not removed: the site's own list code put removed cards back, the filter took them out again, and
      // the end of the list flashed. A hidden card stays where it is, so nothing is redrawn.
      el.style.setProperty('display', 'none', 'important');
      el.setAttribute('data-tv-mt-out', '1');
      var box = el.parentNode;
      // A bare card's column wrapper is hidden too, so the grid doesn't keep a gap.
      if (el.tagName === 'ARTICLE' && !/content-list(?!-)/.test(box.className || '') && box.id !== 'result' && !Array.prototype.some.call(box.children, function(c) { return c.style.display !== 'none'; })) box.style.setProperty('display', 'none', 'important');
    });
  }
  function loadAlts() {
    if (!MTR || !ALTS.length) return;
    var i = 0;
    function one() {
      if (i >= ALTS.length) return;
      var alt = ALTS[i++];
      var n = {}; Object.keys(S).forEach(function(k) { n[k] = S[k]; });
      var url = buildUrl(n, alt.mt, alt.ch);
      // 2.69.0: through the shared gate. A refusal (403, 429, 503) or the pause being on ends the extra searches for this
      // visit instead of carrying on through the rest of them.
      (window.__tvFetch || fetch)(url, { credentials: 'same-origin' }).then(function(r) {
        if (r.status === 429 || r.status === 403 || r.status === 503) { i = ALTS.length; throw 'blocked'; }
        if (!r.ok) throw 'http';
        return r.text();
      }).then(function(html) {
        var doc = new DOMParser().parseFromString(html, 'text/html');
        var list0 = document.querySelector('.content-list'), nA = 0, kA = 0, box = null;
        if (list0 && list0.parentNode) {
          // Their own grid, with the list's classes for the same look, right after the site's list (after it, so the
          // site's list stays the first .content-list for the page loader): cards added into the site's list were
          // dropped when the site redrew it (Rina's 5★STAR GP final never showed).
          box = document.getElementById('tv-alt-list');
          if (!box) { box = document.createElement('div'); box.id = 'tv-alt-list'; box.className = list0.className; list0.parentNode.insertBefore(box, list0.nextSibling); }
        }
        if (box) {
          Array.prototype.forEach.call(doc.querySelectorAll('.content-list .content-list-item'), function(el) {
            var id = idOf(el);
            nA++;
            if (!mtFits(itemTitle(el))) { catLog(itemTitle(el), false, alt.mt || alt.ch); return; }
            var why = whoCheck(el, itemTitle(el));
            if (why) { catLog('[' + why + '] ' + itemTitle(el), false, alt.mt || alt.ch); return; }
            if (id && (box.querySelector('a[href*="/' + id + '"]') || list0.querySelector('a[href*="/' + id + '"]'))) return;
            catLog((el.__tvNoUp ? '[no upload date] ' : '') + itemTitle(el), true, alt.mt || alt.ch); kA++;
            var c = document.importNode(el, true);
            c.__tvMt = 1;
            c.setAttribute('data-tv-mt-in', '1');
            box.appendChild(c);
          });
        }
        if (CAT) CAT.alts.push((alt.mt || alt.ch) + ': ' + nA + ' videos, ' + kA + ' added');
      }).catch(function(err) { if (err === 'blocked') i = ALTS.length; }).then(function() { setTimeout(one, 1300); });
    }
    setTimeout(one, 1500);
  }
  if (MTR && !FAC_MODE) {
    window.__tvNarrowing = true;
    // A card is invisible (its place kept) until the title rule has judged it, so nothing appears and then vanishes.
    var nst = document.createElement('style');
    nst.textContent = '.content-list-item:not([data-tv-mt-in]):not([data-tv-mt-out]){visibility:hidden !important;}';
    (document.head || document.documentElement).appendChild(nst);
    narrowList(); setInterval(function() { if (!(window.__tvRest && window.__tvRest())) narrowList(); }, 700); loadAlts();
    try {
      var nq = false;
      new MutationObserver(function() { if (nq) return; nq = true; requestAnimationFrame(function() { nq = false; narrowList(); }); })
        .observe(document.body, { childList: true, subtree: true });
    } catch (e) {}
  }

  var tries = 0;
  (function tick() {
    if (mount()) return;
    if (++tries < 25) setTimeout(tick, 400);
  })();
  // Faction pages: put the filter bar back above the video grid if it is ever missing once the grid is there.
  if (FAC_MODE) setInterval(function() {
    if (!document.getElementById('tv-fb') && document.querySelector('#tv-fac-main #tv-fac-scroll')) { try { mount(); } catch (e) {} }
  }, 1000);
})();
    """.trimIndent()

    // Tournament Archives filter bar: Sort, Location, Show and Year drop-downs; each choice adds a word to the keyword search.
    private val eventBarJs = """
(function(){
  if (window.__tvEventBar) return;
  var onArchive = location.pathname === '/contents/category/events' || location.pathname === '/contents/category/events/';
  var onShowCat = /^\/contents\/category\//.test(location.pathname) && !/^\/contents\/category\/(iwgp|world-sd|wonder-sd|high_speed|20[0-9]{2}|_2020)\/?$/.test(location.pathname) && !/^\/contents\/category\/(iwgp|world-sd|wonder-sd|high_speed)/.test(location.pathname);
  var onEvSearch = location.pathname.indexOf('/contents/search') === 0 && /[?&]tvev=1/.test(location.search);
  if (!onArchive && !onEvSearch && !onShowCat) return;
  if (!window.AndroidHost || !AndroidHost.eventFiltersJson) return;
  var D = null;
  try { D = JSON.parse(AndroidHost.eventFiltersJson()); } catch (e) {}
  if (!D) return;
  window.__tvEventBar = true;

  // Every choice adds a word to the site's own keyword search and opens that page: one request per choice.
  // The lists are fixed (assets/event_filters.json), so opening a drop-down loads nothing.
  var KINDS = [
    ['sort', null, 'Sort', '並び替え'],
    ['lo', null, 'Location', '開催地'],
    ['sh', null, 'Show', '大会名'],
    ['yr', null, 'Year', '年']
  ];
  var SORTS = [
    ['', '', 'Newest'],
    ['di_s', 'a', 'Oldest'],
    ['pc', 'd', 'Most played'],
    ['fc', 'd', 'Most favorited']
  ];
  var LISTS = {};
  LISTS.lo = [];
  (D.locations || []).forEach(function(c) {
    LISTS.lo.push(['c:' + c.name, c.name, c.search, 'city']);
    (c.venues || []).forEach(function(v) { LISTS.lo.push(['v:' + v.name, v.name, v.search, 'venue']); });
  });
  LISTS.sh = (D.shows || []).map(function(x) { return [x.name, x.name, x.search]; });
  LISTS.yr = [];
  for (var y = new Date().getFullYear(); y >= 2011; y--) LISTS.yr.push([String(y), String(y), String(y)]);

  function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
  function T(en, ja) { return isJa() ? ja : en; }
  function qp(name) {
    var m = new RegExp('[?&]' + name + '=([^&]*)').exec(location.search);
    if (!m) return '';
    try { return decodeURIComponent(m[1].replace(/\+/g, ' ')); } catch (e) { return m[1]; }
  }
  var S = { lo: qp('tvlo'), sh: qp('tvsh'), yr: qp('tvyr'), s: qp('s'), o: qp('o') };
  function find(k, id) { var l = LISTS[k]; for (var i = 0; i < l.length; i++) if (l[i][0] === id) return l[i]; return null; }
  function buildUrl(n) {
    var words = [];
    ['sh', 'lo', 'yr'].forEach(function(k) { var f = find(k, n[k]); if (f) words.push(f[2]); });
    var sortQ = n.s ? 's=' + encodeURIComponent(n.s) + '&o=' + encodeURIComponent(n.o || 'd') : '';
    if (!words.length) return '/contents/category/events' + (sortQ ? '?' + sortQ : '');
    var u = '/contents/search?q%5Bkeyword%5D=' + encodeURIComponent(words.join(' ')) + '&activetab=contents&page=1&tvev=1';
    if (sortQ) u += '&' + sortQ;
    ['lo', 'sh', 'yr'].forEach(function(k) { if (n[k]) u += '&tv' + k + '=' + encodeURIComponent(n[k]); });
    return u;
  }
  function go(patch) {
    var n = {};
    Object.keys(S).forEach(function(k) { n[k] = S[k]; });
    Object.keys(patch).forEach(function(k) { n[k] = patch[k]; });
    location.href = buildUrl(n);
  }

  var st = document.createElement('style');
  st.textContent = [
    '#tv-eb{display:flex;flex-wrap:wrap;align-items:center;gap:12px 14px;margin:6px 0 18px 0;padding:0;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-eb .tv-ebb{box-sizing:border-box;padding:10px 18px;border-radius:10px;border:2px solid rgba(255,255,255,0.45);color:#ffffff;font-size:19px;font-weight:700;line-height:1.2;white-space:nowrap;background:transparent;cursor:pointer;outline:none !important;}',
    '#tv-eb .tv-ebb.tv-on{border-color:#F4C242;color:#F4C242;}',
    '#tv-eb .tv-ebb:focus, #tv-eb .tv-ebb.tv-open{background:#FFB347;border-color:#FFB347;color:#1A1A1A;box-shadow:none !important;}',
    '#tv-ebp{position:fixed;z-index:99100;box-sizing:border-box;padding:12px;border-radius:14px;background:#121922;border:2px solid #2a323c;font-family:Arial,Helvetica,sans-serif;color:#ffffff;max-height:calc(100vh - 40px);overflow-y:auto;scrollbar-width:none;}',
    '#tv-ebp::-webkit-scrollbar{display:none;}',
    '#tv-ebp .tv-ebi{break-inside:avoid;}',
    '#tv-ebp .tv-ebi{box-sizing:border-box;padding:9px 14px;margin:2px 0;border-radius:8px;border:2px solid transparent;font-size:19px;font-weight:600;color:#c9d2dc;outline:none !important;cursor:pointer;white-space:normal;}',
    '#tv-ebp .tv-ebi.tv-cur{color:#F4C242;}',
    '#tv-ebp .tv-ebi:focus{background:#172029;border-color:#F4C242;color:#ffffff;font-weight:700;box-shadow:none !important;}',
    '#tv-ebp .tv-ebcols{column-count:4;column-gap:14px;}',
    '#tv-ebp .tv-ebcity{break-inside:avoid;margin:0 0 10px 0;}',
    '#tv-ebp .tv-ebh{font-weight:700;color:#F4C242;font-size:17px;}',
    '#tv-ebp .tv-ebv{font-size:16px;padding:7px 8px 7px 22px;}',
    '#tv-ebp.tv-lo .tv-ebi{white-space:normal;}',
    'html body .box-sort{display:none !important;}',
    '#tv-ec{display:flex;flex-wrap:wrap;align-items:center;gap:10px 12px;margin:-6px 0 18px 0;padding:0;font-family:Arial,Helvetica,sans-serif;}',
    '#tv-ec .tv-ebl{font-size:17px;color:#9aa6b4;}',
    '#tv-ec .tv-ebchip{box-sizing:border-box;padding:7px 14px;border-radius:20px;background:#172029;border:2px solid #3b4656;color:#ffffff;font-size:17px;font-weight:700;white-space:nowrap;outline:none !important;cursor:pointer;}',
    '#tv-ec .tv-ebchip.tv-clr{background:transparent;border-color:transparent;color:#F4C242;}',
    '#tv-ec .tv-ebchip:focus{background:#FFB347;border-color:#FFB347;color:#1A1A1A;box-shadow:none !important;}'
  ].join('\n');
  (document.head || document.documentElement).appendChild(st);

  var bar = null, btns = [], lastBtn = 0, panel = null, openBtn = null, prevClose = null, chips = [];

  function sortCur() {
    for (var i = 0; i < SORTS.length; i++) if (SORTS[i][0] === S.s && (SORTS[i][0] === '' || SORTS[i][1] === (S.o || 'd'))) return SORTS[i];
    return null;
  }
  function kindInfo(k) { for (var i = 0; i < KINDS.length; i++) if (KINDS[i][0] === k) return KINDS[i]; return null; }
  function labelFor(k) {
    var ki = kindInfo(k);
    if (k === 'sort') {
      var sc = sortCur();
      return { text: T(ki[2], ki[3]) + ': ' + T(sc ? sc[2] : 'Newest', (!sc || sc[2] === 'Newest') ? '新着順' : sc[2]), on: !!S.s };
    }
    var cur = find(k, S[k]);
    return { text: T(ki[2], ki[3]) + (cur ? ': ' + cur[1] : ''), on: !!cur };
  }
  function mount() {
    if (document.getElementById('tv-eb')) return true;
    var anchor = document.querySelector('.box-sort') || document.querySelector('.content-list, [class*="content-list"]');
    if (!anchor || !anchor.parentNode) return false;
    bar = document.createElement('div');
    bar.id = 'tv-eb';
    bar.setAttribute('translate', 'no'); bar.setAttribute('lang', 'en'); bar.className = 'notranslate';
    btns = [];
    KINDS.forEach(function(ki) {
      var b = document.createElement('div');
      b.className = 'tv-ebb';
      b.tabIndex = 0;
      b.setAttribute('role', 'button');
      b.setAttribute('data-k', ki[0]);
      var l = labelFor(ki[0]);
      b.textContent = l.text + ' ▾';
      if (l.on) b.classList.add('tv-on');
      b.addEventListener('click', function() { openPanel(b); });
      btns.push(b);
      bar.appendChild(b);
    });
    anchor.parentNode.insertBefore(bar, anchor);
    buildChips();
    return true;
  }
  function buildChips() {
    var defs = [];
    ['lo', 'sh', 'yr'].forEach(function(k) { var f = find(k, S[k]); if (f) { var p = {}; p[k] = ''; defs.push([f[1], p]); } });
    chips = [];
    if (!defs.length) return;
    var cb = document.createElement('div');
    cb.id = 'tv-ec';
    cb.setAttribute('translate', 'no'); cb.setAttribute('lang', 'en');
    var l = document.createElement('span');
    l.className = 'tv-ebl';
    l.textContent = T('Showing', '絞り込み');
    cb.appendChild(l);
    function chip(text, patch, clr) {
      var d = document.createElement('div');
      d.className = 'tv-ebchip' + (clr ? ' tv-clr' : '');
      d.tabIndex = 0;
      d.setAttribute('role', 'button');
      d.textContent = text;
      d._fn = function() { go(patch); };
      d.addEventListener('click', d._fn);
      chips.push(d);
      cb.appendChild(d);
    }
    defs.forEach(function(x) { chip(x[0] + ' ×', x[1], false); });
    chip(T('Clear all', 'すべて解除'), { lo: '', sh: '', yr: '' }, true);
    bar.parentNode.insertBefore(cb, bar.nextSibling);
    setTimeout(alignBars, 0);
  }

  // Room for a drop-down: when the list would not fit below its button (the filter bar low on a long page, such as a
  // wrestler page under Titles Held), the page scrolls so the bar sits near the top of the screen first. Closing
  // with Back scrolls it back. Returns the button's position after any scroll.
  var roomScroll = null;
  function scrollParent(el) {
    for (var e = el.parentElement; e && e !== document.body; e = e.parentElement) {
      var oy = getComputedStyle(e).overflowY;
      if ((oy === 'auto' || oy === 'scroll') && e.scrollHeight > e.clientHeight + 2) return e;
    }
    return null;
  }
  function makeRoom(btn, pnl) {
    var r = btn.getBoundingClientRect(), vh = window.innerHeight;
    var need = Math.min(pnl.scrollHeight || pnl.offsetHeight || 0, Math.round(vh * 0.7)), below = vh - r.bottom - 22;
    if (need <= below || r.top < 110) return r;
    var top = Math.max(90, vh - need - r.height - 30), delta = r.top - top, sp = scrollParent(btn);
    if (delta <= 0) return r;
    if (!roomScroll) roomScroll = sp ? { el: sp, y: sp.scrollTop } : { el: null, y: window.scrollY };   // switching drop-downs keeps the first place
    if (sp) sp.scrollTop += delta; else window.scrollTo(0, window.scrollY + delta);
    return btn.getBoundingClientRect();
  }
  function giveBackRoom() {
    var rs = roomScroll; roomScroll = null;
    if (!rs) return;
    try { if (rs.el) rs.el.scrollTop = rs.y; else window.scrollTo(0, rs.y); } catch (e) {}
  }

  function closePanel(refocus) {
    if (panel && panel.parentNode) panel.parentNode.removeChild(panel);
    panel = null;
    if (refocus) giveBackRoom();
    if (openBtn) openBtn.classList.remove('tv-open');
    var b = openBtn; openBtn = null;
    if (prevClose) { window.__tvMenuClose = prevClose; prevClose = null; }
    try { if (window.AndroidHost && AndroidHost.setSideMenuOpen) AndroidHost.setSideMenuOpen(false); } catch (e) {}
    if (refocus && b) { try { b.focus(); } catch (e) {} }
  }
  function item(text, cur, fn) {
    var d = document.createElement('div');
    d.className = 'tv-ebi' + (cur ? ' tv-cur' : '');
    d.tabIndex = -1;
    d.textContent = text;
    d.addEventListener('click', fn);
    d._fn = fn;
    return d;
  }
  function openPanel(btn) {
    if (panel) closePanel(false);
    var k = btn.getAttribute('data-k');
    panel = document.createElement('div');
    panel.setAttribute('translate', 'no'); panel.setAttribute('lang', 'en');
    panel.id = 'tv-ebp';
    var first = null;
    if (k === 'sort') {
      SORTS.forEach(function(r) {
        var cur = (r[0] === S.s) && (r[0] === '' || r[1] === (S.o || 'd'));
        var it = item(r[2], cur, function() { go({ s: r[0], o: r[1] }); });
        panel.appendChild(it);
        if (cur) first = it; else if (!first) first = it;
      });
    } else if (k === 'lo') {
      panel.className = 'tv-lo';
      first = item(T('All locations', 'すべての開催地'), !S.lo, function() { go({ lo: '' }); });
      panel.appendChild(first);
      var cols = document.createElement('div');
      cols.className = 'tv-ebcols';
      var block = null;
      LISTS.lo.forEach(function(r) {
        var it = item(r[3] === 'city' ? r[1] : r[1], r[0] === S.lo, function() { go({ lo: r[0] }); });
        if (r[3] === 'city') {
          block = document.createElement('div');
          block.className = 'tv-ebcity';
          it.classList.add('tv-ebh');
          cols.appendChild(block);
        } else it.classList.add('tv-ebv');
        if (block) block.appendChild(it);
        if (r[0] === S.lo) first = it;
      });
      panel.appendChild(cols);
    } else {
      first = item(T('All', 'すべて'), !S[k], function() { var p = {}; p[k] = ''; go(p); });
      panel.appendChild(first);
      LISTS[k].forEach(function(r) {
        var it = item(r[1], r[0] === S[k], function() { var p = {}; p[k] = r[0]; go(p); });
        panel.appendChild(it);
        if (r[0] === S[k]) first = it;
      });
      if (k === 'yr') panel.style.columnCount = 2;
      if (k === 'sh') { panel.style.columnCount = 3; panel.style.columnGap = '10px'; }
    }
    document.body.appendChild(panel);
    var r = makeRoom(btn, panel);
    panel.style.top = Math.max(10, r.bottom + 8) + 'px';
    if (k === 'lo') { panel.style.left = '30px'; panel.style.right = '30px'; }
    else panel.style.left = Math.max(10, Math.min(r.left, window.innerWidth - (k === 'yr' ? 480 : (k === 'sh' ? 900 : 440)))) + 'px';
    if (k === 'yr') panel.style.width = '440px';
    if (k === 'sh') panel.style.width = '880px';
    btn.classList.add('tv-open');
    openBtn = btn;
    prevClose = window.__tvMenuClose || null;
    window.__tvMenuClose = function() { closePanel(true); return true; };
    try { if (window.AndroidHost && AndroidHost.setSideMenuOpen) AndroidHost.setSideMenuOpen(true); } catch (e) {}
    try { first.focus(); first.scrollIntoView({ block: 'nearest' }); } catch (e) {}
  }
  function move(dir) {
    var cur = document.activeElement;
    var items = Array.prototype.slice.call(panel.querySelectorAll('.tv-ebi'));
    var i = items.indexOf(cur);
    if (i === -1) { if (items[0]) items[0].focus(); return; }
    var cr = cur.getBoundingClientRect(), cx = cr.left + cr.width / 2, cy = cr.top + cr.height / 2;
    var best = null, bs = 1e9;
    items.forEach(function(it) {
      if (it === cur) return;
      var r = it.getBoundingClientRect(), dx = r.left + r.width / 2 - cx, dy = r.top + r.height / 2 - cy, prim, orth;
      if (dir === 'down') { if (dy <= 4) return; prim = dy; orth = Math.abs(dx); }
      else if (dir === 'up') { if (dy >= -4) return; prim = -dy; orth = Math.abs(dx); }
      else if (dir === 'right') { if (dx <= 4) return; prim = dx; orth = Math.abs(dy); }
      else { if (dx >= -4) return; prim = -dx; orth = Math.abs(dy); }
      var sc = prim + orth * 2;
      if (sc < bs) { bs = sc; best = it; }
    });
    if (best) { best.focus(); try { best.scrollIntoView({ block: 'nearest' }); } catch (e) {} }
  }

  function stop(e) { e.preventDefault(); e.stopImmediatePropagation(); }
  function cards() { return document.querySelectorAll('a.tv-thumbnail-link, .content-list-item a[href]'); }
  function firstCard() {
    var l = cards();
    for (var i = 0; i < l.length; i++) { var q = l[i].getBoundingClientRect(); if (q.width > 0 && q.height > 0) return l[i]; }
    return null;
  }
  function cardAbove(a) {
    var r = a.getBoundingClientRect(), l = cards();
    for (var i = 0; i < l.length; i++) { var q = l[i].getBoundingClientRect(); if (q.width > 0 && q.height > 0 && q.top < r.top - 10) return true; }
    return false;
  }
  function focusScroll(el) { try { el.focus(); el.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (x) {} }

  window.addEventListener('keydown', function(e) {
    var k = e.keyCode;
    if (document.documentElement.classList.contains('tv-sm-open')) return;
    if (panel) {
      if (k === 38) { stop(e); move('up'); }
      else if (k === 40) { stop(e); move('down'); }
      else if (k === 37) { stop(e); move('left'); }
      else if (k === 39) { stop(e); move('right'); }
      else if (k === 13 || k === 23) { var a = document.activeElement; if (a && a._fn) { stop(e); a._fn(); } }
      else if (k === 27) { stop(e); closePanel(true); }
      return;
    }
    var ae = document.activeElement;
    if (!ae) return;
    var bi = btns.indexOf(ae);
    if (bi !== -1) {
      lastBtn = bi;
      if (k === 39) { stop(e); if (bi < btns.length - 1) btns[bi + 1].focus(); }
      else if (k === 37) { if (bi > 0) { stop(e); btns[bi - 1].focus(); } }
      else if (k === 40) { var c = chips.length ? chips[0] : firstCard(); if (c) { stop(e); focusScroll(c); } }
      else if (k === 13 || k === 23) { stop(e); openPanel(ae); }
      return;
    }
    var ci = chips.indexOf(ae);
    if (ci !== -1) {
      if (k === 39) { stop(e); if (ci < chips.length - 1) chips[ci + 1].focus(); }
      else if (k === 37) { if (ci > 0) { stop(e); chips[ci - 1].focus(); } }
      else if (k === 38) { stop(e); var ub = btns[Math.min(lastBtn, btns.length - 1)] || btns[0]; if (ub) ub.focus(); }
      else if (k === 40) { var fc = firstCard(); if (fc) { stop(e); focusScroll(fc); } }
      else if (k === 13 || k === 23) { stop(e); if (ae._fn) ae._fn(); }
      return;
    }
    if (k === 38 && bar && ae.tagName === 'A' && ae.closest && ae.closest('.content-list, [class*="content-list"]') && !cardAbove(ae)) {
      stop(e);
      var tb = chips.length ? chips[0] : (btns[Math.min(lastBtn, btns.length - 1)] || btns[0]);
      if (tb) focusScroll(tb);
    }
  }, true);

  // Line the bar and the chip row up with the left edge of the first thumbnail.
  function alignBars() {
    try {
      var t = document.querySelector('.content-list-item .tv-thumbnail-link') || document.querySelector('.content-list-item img') || document.querySelector('.content-list-item');
      if (!t) return;
      var target = t.getBoundingClientRect().left;
      ['tv-eb', 'tv-ec'].forEach(function(id) {
        var el = document.getElementById(id);
        if (!el) return;
        el.style.marginLeft = '0px';
        el.style.marginLeft = (target - el.getBoundingClientRect().left) + 'px';
      });
    } catch (e) {}
  }
  window.addEventListener('resize', alignBars);
  [300, 900, 2000, 4000, 7000].forEach(function(ms) { setTimeout(alignBars, ms); });

  var tries = 0;
  (function tick() { if (mount()) return; if (++tries < 25) setTimeout(tick, 400); })();
})();
    """.trimIndent()

    private val listNavJs = """
        (function(){
          if (window.__tvListNav) return;
          window.__tvListNav = true;
          // 3.4.0: a video page was opened, so the site's viewing history may have changed: the home page asks My page
          // again next time (loadRecentlyWatched). Otherwise the home page uses its saved Recently Watched row for 30 min.
          if (/^\/(set\/[0-9]+\/)?contents\/[0-9]+/.test(location.pathname)) { try { localStorage.setItem('tvRecentDirty', '1'); } catch (e) {} }
          if (/[?&]tvcomm=/.test(location.search)) return;   // the Community page does its own key handling

          function isHome() {
            var p = location.pathname;
            return p === '/' || p === '/index.html' || p === '';
          }

          function stops() {
            return Array.from(document.querySelectorAll('a.tv-thumbnail-link')).filter(function(a) {
              if (a.closest('.slick-cloned')) return false;
              var r = a.getBoundingClientRect();
              return r.width > 0 && r.height > 0;
            });
          }

          function cardRect(a) {
            var c = a.closest('.content-list-item, article') || a;
            return c.getBoundingClientRect();
          }

          function go(from, dir) {
            var list = stops();
            var fr = cardRect(from);
            var fx = fr.left + fr.width / 2;
            var best = null, bestTop = 0, bestDx = 0;
            list.forEach(function(a) {
              if (a === from) return;
              var r = cardRect(a);
              var rowGap = dir > 0 ? (r.top - fr.top) : (fr.top - r.top);
              if (rowGap < fr.height * 0.5) return;
              var top = r.top;
              var dx = Math.abs(r.left + r.width / 2 - fx);
              var closerRow = best === null || (dir > 0 ? top < bestTop - 10 : top > bestTop + 10);
              var sameRow = best !== null && Math.abs(top - bestTop) <= 10;
              if (closerRow || (sameRow && dx < bestDx)) {
                best = a; bestTop = top; bestDx = dx;
              }
            });
            return best;
          }

          document.addEventListener('keydown', function(e) {
            if (e.keyCode !== 38 && e.keyCode !== 40) return;
            if (isHome()) return;
            var ae = document.activeElement;
            if (!ae || !ae.classList || !ae.classList.contains('tv-thumbnail-link')) return;
            var target = go(ae, e.keyCode === 40 ? 1 : -1);
            if (!target) return;   // nothing above/below yet: leave it to the page (header, or more videos loading)
            e.preventDefault();
            e.stopPropagation();
            try { target.focus({ preventScroll: true }); } catch (err) { target.focus(); }
            target.scrollIntoView({ behavior: 'smooth', block: 'center' });
          }, true);
        })();
    """.trimIndent()

    private val stage1TestGridJs = """
        (function(){
          if (document.getElementById('tv-test-grid')) return;

          function isHomePage() {
            var path = window.location.pathname;
            return path === '/' || path === '/index.html' || path === '';
          }

          function sanitizeTitle(txt) {
            if (!txt) return 'Stardom World Video';
            return txt.replace(/月額見放題/g, '')
                      .replace(/Unlimited viewing for a monthly fee/gi, '')
                      .replace(/Monthly subscription available/gi, '')
                      .replace(/Monthly subscription/gi, '')
                      .replace(/\s+/g, ' ')
                      .trim();
          }

          function sanitizeTitle(txt) {
            if (!txt) return 'Stardom World Video';
            return txt.replace(/月額見放題/g, '')
                      .replace(/Unlimited viewing for a monthly fee/gi, '')
                      .replace(/Monthly subscription available/gi, '')
                      .replace(/Monthly subscription/gi, '')
                      .replace(/Registration date\s*[:：]?\s*\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/gi, '')
                      .replace(/お気に入り登録日\s*[:：]?\s*\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/gi, '')
                      .replace(/登録日\s*[:：]?\s*\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/gi, '')
                      .replace(/Registration date\s*[:：]?/gi, '')
                      .replace(/お気に入り登録日\s*[:：]?/g, '')
                      .replace(/登録日\s*[:：]?/g, '')
                      .replace(/\d{4}[\/\.\-]\d{2}[\/\.\-]\d{2}/g, '')
                      .replace(/\s+/g, ' ')
                      .trim();
          }

          function styleSubPageTextBoxes() {
            if (isHomePage()) return;
            var boxes = document.querySelectorAll('.content-info-box, .content-info-box *, .content-list-item h3, .tile-inner h3, .box-content h3');
            boxes.forEach(function(b) {
              b.style.setProperty('background', '#1a1a1a', 'important');
              b.style.setProperty('background-color', '#1a1a1a', 'important');
              b.style.setProperty('color', '#ffffff', 'important');
            });
          }

          function sanitizeSubPageTitles() {
            var path = window.location.pathname;
            if (path === '/' || path === '/index.html' || path === '' || path === '/contents') return;

            var dateEls = document.querySelectorAll('.date, .fav-date, .text-sub, [class*="date"]');
            dateEls.forEach(function(d) {
              if (d.textContent && (d.textContent.indexOf('登録日') !== -1 || d.textContent.indexOf('Registration') !== -1)) {
                d.style.setProperty('display', 'none', 'important');
              }
            });

            var subTitles = document.querySelectorAll('.content-info-box h3, .content-list-item h3, .content-list-item a, .box-content h3');
            subTitles.forEach(function(el) {
              if (el.textContent && (el.textContent.indexOf('月額見放題') !== -1 || el.textContent.indexOf('Unlimited viewing') !== -1 || el.textContent.indexOf('Registration date') !== -1 || el.textContent.indexOf('お気に入り登録日') !== -1 || el.textContent.indexOf('登録日') !== -1)) {
                el.textContent = sanitizeTitle(el.textContent);
              }
            });
          }

          function applySubPageCardBackground() {
            var path = window.location.pathname;
            if (path === '/' || path === '/index.html' || path === '' || path === '/contents') return;

            var titleBoxes = document.querySelectorAll('.content-info-box, .content-list-item h3');
            titleBoxes.forEach(function(box) {
              box.style.setProperty('background', '#1a1a1a', 'important');
              box.style.setProperty('background-color', '#1a1a1a', 'important');
            });
          }

          var HOME_ROWS_SHOWN = 1;
          // Every site row on the home page, for the menu's Home list (tvHomeRowsV1): an English and a Japanese name per
          // row (the page shows whichever language it is in when it is read) and its View All address.
          function saveHomeRowList(rows) {
            try {
              var list = (rows || []).filter(function(r) { return r.title && r.viewAll; }).map(function(r) { return [r.title.replace(/\s+/g, ' ').trim(), r.viewAll]; });
              if (!list.length) return;
              var JA = /[\u3040-\u30ff\u3400-\u9fff]/, prev = {};
              try { (JSON.parse(localStorage.getItem('tvHomeRowsV1') || '[]') || []).forEach(function(r) { if (r && r[1]) prev[r[1]] = r; }); } catch (e) {}
              localStorage.setItem('tvHomeRowsV1', JSON.stringify(list.map(function(r) {
                var pr = prev[r[1]], en = null, ja = null;
                if (pr) { var pj = pr[2] || pr[0]; if (JA.test(pr[0])) ja = pr[0]; else { en = pr[0]; if (JA.test(pj)) ja = pj; } }
                if (JA.test(r[0])) ja = r[0]; else en = r[0];
                return [en || ja, r[1], ja || en];
              })));
            } catch (e) {}
          }

          function extractAllHomeRows() {
            var sections = document.querySelectorAll('.box-section, section, [class*="box-section"]');
            var result = [];
            var seenTitles = {};

            sections.forEach(function(sec) {
              if (sec.closest('header') || sec.id.includes('tv') || sec.id.includes('hero') || sec.classList.contains('box-main')) return;

              var titleEl = sec.querySelector('.ttl-md, .ttl-lg, h2, h1');
              var title = titleEl ? titleEl.textContent.trim() : '';
              if (!title || seenTitles[title]) return;

              var items = Array.from(sec.querySelectorAll('.content-list-item, article')).filter(function(el) {
                return !el.classList.contains('slick-cloned');
              });

              if (items.length === 0) return;

              var dataList = [];
              var seenHrefs = {};

              items.forEach(function(item) {
                var link = item.querySelector('a[href*="/contents/"], a[href*="/set/"]');
                if (!link || !link.href) return;

                var href = link.href;
                if (seenHrefs[href]) return;
                seenHrefs[href] = true;

                var thumbInner = item.querySelector('.content-thumbnail-box-inner, [style*="background-image"]');
                var imgEl = item.querySelector('img');
                var titleBox = item.querySelector('h3, .ttl-xs, .content-info-box');

                var itemTitle = titleBox ? sanitizeTitle(titleBox.textContent) : 'Stardom World Video';

                var bgUrl = '';
                if (thumbInner) {
                  var bg = thumbInner.style.backgroundImage || getComputedStyle(thumbInner).backgroundImage;
                  var m = bg.match(/url\(['"]?(.*?)['"]?\)/);
                  if (m && m[1]) bgUrl = m[1];
                }
                if (!bgUrl && imgEl) {
                  bgUrl = imgEl.src;
                }

                dataList.push({ href: href, title: itemTitle, bgUrl: bgUrl });
              });

              // The row's "view all" link on the site: a link with a more / view all label, else the
              // heading's own link, else a category link that is not one of the video cards.
              var viewAll = '';
              var moreRe = /view\s*all|see\s*all|more|一覧|すべて|もっと|全て/i;
              var secLinks = Array.from(sec.querySelectorAll('a[href]')).filter(function(a) {
                return !a.closest('.content-list-item, article, .slick-cloned') && a.getAttribute('href') && a.getAttribute('href').indexOf('#') !== 0 && a.getAttribute('href').indexOf('javascript') !== 0;
              });
              for (var li = 0; li < secLinks.length && !viewAll; li++) {
                if (moreRe.test(secLinks[li].textContent || '') || moreRe.test(secLinks[li].className || '')) viewAll = secLinks[li].href;
              }
              if (!viewAll && titleEl) {
                var titleLink = titleEl.closest('a') || titleEl.querySelector('a');
                if (titleLink && titleLink.href) viewAll = titleLink.href;
              }
              if (!viewAll) {
                for (var lj = 0; lj < secLinks.length && !viewAll; lj++) {
                  if (/\/contents\/category\/|\/category\//.test(secLinks[lj].href)) viewAll = secLinks[lj].href;
                }
              }

              if (dataList.length > 0) {
                seenTitles[title] = true;
                result.push({ title: title, items: dataList, viewAll: viewAll });
              }
            });
            return result;
          }

          var HERO_FALLBACK = 'https://www.stardom-world.com/file_upload/images/mv_06.jpg';

          function heroUrlOf(img) {
            var u = img.getAttribute('data-src') || img.getAttribute('data-lazy') || img.getAttribute('data-original') || img.currentSrc || img.src || '';
            if (!u || u.indexOf('data:') === 0) u = img.src || '';
            if (!u || u.indexOf('data:') === 0) return '';
            try { u = new URL(u, location.href).href; } catch (err) {}
            return u;
          }

          function isHeroDup(el) {
            return !!(el.closest && el.closest('.slick-cloned, .swiper-slide-duplicate, .owl-item.cloned'));
          }

          // Reads every slide of the site's own hero banner from the live page
          // (the hero is built late by the site's scripts, so this is re-run
          // every second) and hides the original so it can't show at the bottom.
          function collectHeroSlides() {
            var grid = document.getElementById('tv-test-grid');
            var slides = [];
            var seen = {};
            var sources = [];

            function add(url, link, srcEl) {
              if (!url || seen[url]) return;
              seen[url] = true;
              slides.push({ href: link || '#', bgUrl: url });
              if (srcEl && sources.indexOf(srcEl) === -1) sources.push(srcEl);
            }

            var sel = '.main-visual, .box-main-visual, .slider-inner, [class*="main-visual"], [class*="mainvisual"], [class*="mainVisual"], [class*="hero"], [class*="Hero"], [class*="kv"], .swiper, .swiper-container, .slick-slider, [class*="slider"], [class*="carousel"]';
            var cands = Array.from(document.querySelectorAll(sel)).filter(function(el) {
              if (grid && grid.contains(el)) return false;
              if (el.id && el.id.indexOf('tv-') === 0) return false;
              if (el.closest('header, footer, .box-header, #tv-header-flex-wrapper, #tv-test-grid')) return false;
              if (el.querySelector('.content-list-item, article, .tile-inner')) return false;
              return !!el.querySelector('img, [style*="background-image"]');
            });

            cands.forEach(function(cand) {
              Array.from(cand.querySelectorAll('img')).forEach(function(img) {
                if (isHeroDup(img)) return;
                if (img.naturalWidth > 0 && img.naturalWidth < 500) return;
                var a = img.closest('a[href]');
                add(heroUrlOf(img), a ? a.href : '', cand);
              });
              var bgEls = Array.from(cand.querySelectorAll('[style*="background-image"]'));
              if (cand.getAttribute('style') && cand.getAttribute('style').indexOf('background-image') !== -1) bgEls.unshift(cand);
              bgEls.forEach(function(el) {
                if (isHeroDup(el)) return;
                var m = (el.style.backgroundImage || '').match(/url\(['"]?(.*?)['"]?\)/);
                if (m && m[1] && m[1].indexOf('data:') === -1) {
                  var a = el.closest('a[href]') || el.querySelector('a[href]');
                  add(m[1], a ? a.href : '', cand);
                }
              });
            });

            // Last resort: any very wide banner-shaped image outside the grid/header
            if (slides.length === 0) {
              Array.from(document.querySelectorAll('img')).forEach(function(img) {
                if (grid && grid.contains(img)) return;
                if (img.closest('header, footer, .box-header, #tv-header-flex-wrapper, #tv-test-grid, .content-list-item, article')) return;
                if (img.naturalWidth >= 1000 && img.naturalWidth / Math.max(img.naturalHeight, 1) >= 1.8) {
                  var a = img.closest('a[href]');
                  add(heroUrlOf(img), a ? a.href : '', img.closest('section, .box-section, div') || img);
                }
              });
            }

            return { slides: slides.slice(0, 8), sources: sources };
          }

          function extractHeroBanner() {
            var found = collectHeroSlides();
            if (found.slides.length > 0) return found.slides[0];
            return { href: '#', bgUrl: HERO_FALLBACK };
          }

          function showHeroSlide(idx) {
            var slides = window.__tvHeroSlides || [];
            if (!slides.length) return;
            idx = (idx + slides.length) % slides.length;
            window.__tvHeroIdx = idx;
            var card = document.querySelector('.tv-hero-card');
            if (!card) return;
            var img = card.querySelector('img');
            if (!img) return;
            var slide = slides[idx];
            img.style.transition = 'opacity 0.35s ease';
            img.style.setProperty('opacity', '0', 'important');
            setTimeout(function() {
              img.src = slide.bgUrl;
              card.href = slide.href || '#';
              img.style.setProperty('opacity', '1', 'important');
            }, 350);
            var dots = document.querySelectorAll('#tv-hero-dots span');
            dots.forEach(function(d, i) {
              d.style.background = (i === idx) ? '#FFB347' : 'rgba(255,255,255,0.55)';
            });
          }

          // 2.84.5: the site's own banner is read until its slides have stayed the same for 3 checks in a row (or for 30 s
          // at most); then its slider is stopped and taken off the page, with its pictures, and the page is no longer
          // searched every second. Our banner keeps the slides it read.
          function stopSiteHero(sources) {
            sources.forEach(function(el) {
              try {
                var jq = window.jQuery;
                if (jq) {
                  jq(el).find('.slick-initialized').addBack('.slick-initialized').each(function() { try { jq(this).slick('slickPause'); jq(this).slick('unslick'); } catch (e) {} });
                  jq(el).find('.owl-carousel').addBack('.owl-carousel').each(function() { try { jq(this).trigger('stop.owl.autoplay'); } catch (e) {} });
                }
                Array.prototype.forEach.call([el].concat(Array.prototype.slice.call(el.querySelectorAll('.swiper, .swiper-container'))), function(sw) {
                  try { if (sw.swiper) { if (sw.swiper.autoplay) sw.swiper.autoplay.stop(); sw.swiper.destroy(true, true); } } catch (e) {}
                });
                if (el.parentNode) el.parentNode.removeChild(el);
              } catch (e) {}
            });
          }
          function updateHero() {
            if (!isHomePage() || window.__tvHeroDone) return;
            var found = collectHeroSlides();
            window.__tvHeroTicks = (window.__tvHeroTicks || 0) + 1;
            var sig0 = found.slides.map(function(x) { return x.bgUrl; }).join('|');
            window.__tvHeroSame = found.slides.length && sig0 === window.__tvHeroSig ? (window.__tvHeroSame || 0) + 1 : 0;
            if (window.__tvHeroSame >= 3 || window.__tvHeroTicks >= 30) {
              window.__tvHeroDone = true;
              stopSiteHero(found.sources);
              return;
            }

            // Hide the site's original hero (wherever it ended up) every tick
            found.sources.forEach(function(el) {
              el.style.setProperty('display', 'none', 'important');
              el.style.setProperty('visibility', 'hidden', 'important');
              el.style.setProperty('height', '0px', 'important');
            });

            if (!found.slides.length) return;
            var sig = found.slides.map(function(x) { return x.bgUrl; }).join('|');
            if (window.__tvHeroSig === sig) return;
            window.__tvHeroSig = sig;
            window.__tvHeroSlides = found.slides;

            var container = document.getElementById('tv-hero-container');
            if (!container) return;
            container.style.position = 'relative';

            var dots = document.getElementById('tv-hero-dots');
            if (dots) dots.remove();
            if (found.slides.length > 1) {
              dots = document.createElement('div');
              dots.id = 'tv-hero-dots';
              dots.style.cssText = 'position:absolute; left:0; right:0; bottom:14px; text-align:center; pointer-events:none;';
              found.slides.forEach(function() {
                var d = document.createElement('span');
                d.style.cssText = 'display:inline-block; width:12px; height:12px; border-radius:50%; margin:0 6px; background:rgba(255,255,255,0.55);';
                dots.appendChild(d);
              });
              container.appendChild(dots);
            }

            window.__tvHeroIdx = 0;
            showHeroSlide(0);

            if (window.__tvHeroTimer) clearInterval(window.__tvHeroTimer);
            if (found.slides.length > 1) {
              window.__tvHeroTimer = setInterval(function() {
                if (Date.now() < (window.__tvHeroPausedUntil || 0)) return;
                if (window.__tvRest && window.__tvRest()) return;
                if (!isHomePage()) return;
                showHeroSlide((window.__tvHeroIdx || 0) + 1);
              }, 5000);
            }
          }

          function renderCustomTvGrid() {
            if (!isHomePage()) return;
            if (document.getElementById('tv-test-grid')) return;

            var header = document.querySelector('header, .box-header, .nav-inner');
            if (!header) return;

            // Ensure top header sits in normal block flow at top
            header.style.setProperty('position', 'relative', 'important');
            header.style.setProperty('top', '0px', 'important');
            header.style.setProperty('margin-top', '0px', 'important');
            header.style.setProperty('margin-bottom', '0px', 'important');
            header.style.setProperty('border', 'none', 'important');
            header.style.setProperty('box-shadow', 'none', 'important');

            if (document.body) {
              document.body.style.setProperty('margin-top', '0px', 'important');
              document.body.style.setProperty('padding-top', '0px', 'important');
            }

            // Insert a clean 75px visible spacer element directly under the header
            var headerSpacer = document.getElementById('tv-header-spacer');
            if (!headerSpacer) {
              headerSpacer = document.createElement('div');
              headerSpacer.id = 'tv-header-spacer';
              headerSpacer.style.cssText = 'width:100%; height:75px !important; display:block; clear:both; margin:0 0 15px 0 !important; padding:0; border:none; background:transparent;';
              if (header.nextSibling) {
                header.parentNode.insertBefore(headerSpacer, header.nextSibling);
              } else {
                header.parentNode.appendChild(headerSpacer);
              }
            }

            var heroData = extractHeroBanner();
            var allRowsData = extractAllHomeRows();
            // 2.77.0: the menu's Home list keeps every row the site's home page has (title and View All address, read
            // from this same page: no extra request), but the home page itself only draws the first row (New). The other
            // rows were a dozen rows of pictures the TV had to load and keep on every visit to the home page.
            saveHomeRowList(allRowsData);
            // the first three New videos, for the menu's Home shelf (2.78.0)
            try {
              if (allRowsData && allRowsData[0] && allRowsData[0].items) localStorage.setItem('tvHomeNewV1', JSON.stringify(allRowsData[0].items.slice(0, 3).map(function(x) { return { href: x.href, title: x.title, bg: x.bgUrl || '' }; })));
              // the whole New row (2.102.0): StarScope's Log a show lists the new shows not logged yet (assets/starcards.js)
              if (allRowsData && allRowsData[0] && allRowsData[0].items) localStorage.setItem('tvHomeNewAllV1', JSON.stringify({ t: Date.now(), items: allRowsData[0].items.map(function(x) { return { href: x.href, title: x.title, bg: x.bgUrl || '' }; }) }));
            } catch (e) {}
            if (allRowsData && allRowsData.length > HOME_ROWS_SHOWN) allRowsData = allRowsData.slice(0, HOME_ROWS_SHOWN);

            // Hide original desktop site carousels, news lists, and old hero banners ONLY on home page
            var origContent = document.querySelectorAll('.content-list, .box-section, .main-visual, .slider-inner, .box-main-visual, .container.box-main, .news-wrap, [class*="main-visual"], [class*="slider"]');
            origContent.forEach(function(el) {
              if (!el.closest('header') && !el.id.includes('tv')) {
                el.style.setProperty('display', 'none', 'important');
                el.style.setProperty('visibility', 'hidden', 'important');
                el.style.setProperty('height', '0px', 'important');
              }
            });

            var gridDiv = document.createElement('div');
            gridDiv.id = 'tv-test-grid';
            gridDiv.style.cssText = 'width:100%; margin:0; padding:0; box-sizing:border-box; relative; z-index:100; border:none;';

            var html = '';

            // 1. Single Un-Cropped Hero Banner Image (With 75px header spacing)
            if (heroData && heroData.bgUrl) {
              html += '<div id="tv-hero-container" style="width:95%; height:auto; margin:0 auto 35px auto !important; padding:0 !important; box-sizing:border-box; border:none; clear:both;">' +
                '<a class="tv-hero-card" tabindex="0" href="' + heroData.href + '" style="display:block; width:100%; height:auto; text-decoration:none; outline:none; border:none; border-radius:18px; overflow:hidden; box-sizing:border-box; cursor:pointer; margin:0; padding:0;"><img src="' + heroData.bgUrl + '" style="width:100%; height:auto; display:block; margin:0 auto; padding:0; border:none; outline:none; box-sizing:border-box;" /></a>' +
                '</div>';
            }

            // 2. All Category Video Rows
            html += '<div style="max-width:1440px; margin:0 auto; padding:0 24px; box-sizing:border-box;">';

            var cardCss = 'flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); background:#1a1a1a; border-radius:8px; overflow:hidden; cursor:pointer; box-sizing:border-box; text-decoration:none; display:block;';
            var imgCss = 'width:100%; aspect-ratio:16/9; height:auto; min-height:165px; background:#172029; background-size:cover; background-position:center; display:flex; align-items:center; justify-content:center; color:#F4C242; font-size:20px; font-weight:bold; border-radius:8px 8px 0 0;';
            var titleCss = 'word-break:normal; overflow-wrap:break-word; hyphens:none; padding:12px 14px; color:#fff; font-size:15px; font-weight:bold; display:-webkit-box; -webkit-line-clamp:4; -webkit-box-orient:vertical; overflow:hidden; text-overflow:ellipsis; line-height:1.45em; min-height:5.8em; max-height:6.2em; box-sizing:border-box;';

            if (allRowsData && allRowsData.length > 0) {
              allRowsData.forEach(function(rowSec) {
                html += '<div style="margin-bottom:35px;"><h2 tabindex="-1" style="display:flex !important; align-items:center; color:#ffffff !important; font-family:Arial,Helvetica,sans-serif !important; font-size:22px; line-height:1.2; margin:0 0 14px 0; font-weight:700 !important; outline:none !important; user-select:none !important;"><span style="display:block; flex:0 0 auto; width:8px; height:26px; background:#F4C242; margin-right:12px;"></span><span>' + rowSec.title + '</span></h2><div class="tv-grid-row" style="display:flex; flex-direction:row; gap:24px; overflow-x:auto; scroll-behavior:smooth; padding:12px 10px; margin:0 -10px;">';
                rowSec.items.forEach(function(item) {
                  var bgStyle = item.bgUrl ? 'background-image:url(' + (window.__tvThumb ? window.__tvThumb(item.bgUrl) : item.bgUrl) + ');' : '';
                  html += '<a class="tv-card" tabindex="0" href="' + item.href + '" style="' + cardCss + '"><div style="' + imgCss + ' ' + bgStyle + '"></div><div style="' + titleCss + '">' + item.title + '</div></a>';
                });
                if (rowSec.viewAll) {
                  var viewAllJa = document.cookie.indexOf('googtrans=/ja/ja') !== -1;
                  html += '<a class="tv-card notranslate" tabindex="0" href="' + rowSec.viewAll + '" style="flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); box-sizing:border-box; border-radius:8px; background:#11171E; border:2px solid #2a323c; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:10px; text-decoration:none; cursor:pointer; color:#ffffff; font-family:Arial,Helvetica,sans-serif; font-size:24px; font-weight:bold; min-height:165px;"><span>' + (viewAllJa ? 'すべて見る' : 'View All') + '</span><span style="color:#F4C242; font-size:34px; line-height:1;">&#8594;</span></a>';
                }
                html += '</div></div>';
              });
            }

            // 2.132.1: no Return to Top button at the bottom of the home page (Up from the rows already gets back to the top)
            html += '<div style="height:60px"></div>';

            html += '</div>';

            gridDiv.innerHTML = html;

            // Insert gridDiv directly AFTER headerSpacer
            var insertTarget = headerSpacer || header;
            if (insertTarget.nextSibling) {
              insertTarget.parentNode.insertBefore(gridDiv, insertTarget.nextSibling);
            } else {
              insertTarget.parentNode.appendChild(gridDiv);
            }

            updateHero();
            var firstFocus = gridDiv.querySelector('.tv-hero-card, .tv-card');
            if (firstFocus) firstFocus.focus();
            // 3.6.9: the live row's tiles (next live, PPV, the show after) go in now, with the grid, instead of at the
            // menu's next 1.5 s tick, one by one, which kept the top of the page changing for seconds
            try { if (window.__tvLiveTick) window.__tvLiveTick(); } catch (e) {}

            startAccountRows(cardCss, imgCss, titleCss);
          }

          // Two extra rows at the bottom of the home page for signed-in viewers: "Recently Watched" (the site's
          // Viewing history) and "Favorites" (the first 12, then a "Show All" tile). Nothing is added when
          // signed out or when the list is empty.
          function escHtml(t) {
            return String(t).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
          }

          function cleanHistoryTitle(t) {
            return sanitizeTitle(t || '')
              .replace(/(Viewing date|視聴日時|視聴日)\s*[:：]?\s*[0-9.\/\- :]*/gi, '')
              .replace(/\s+/g, ' ')
              .trim();
          }

          function absUrl(u) {
            try { return new URL(u, location.origin).href; } catch (e) { return u; }
          }

          // The video cards listed under the heading that matches headRe, up to the next heading.
          function extractList(doc, headRe, limit) {
            var heads = Array.from(doc.querySelectorAll('h1, h2, h3, h4, h5, .ttl-md, .ttl-lg'));
            var hi = -1;
            for (var i = 0; i < heads.length; i++) {
              if (headRe.test(heads[i].textContent || '')) { hi = i; break; }
            }
            if (hi < 0) return [];
            var head = heads[hi];
            var nextHead = null;
            for (var j = hi + 1; j < heads.length; j++) {
              if (!heads[j].closest('.content-list-item, article')) { nextHead = heads[j]; break; }
            }
            var out = [];
            var seen = {};
            Array.from(doc.querySelectorAll('.content-list-item, article')).forEach(function(item) {
              if (item.closest('.slick-cloned')) return;
              if (!(head.compareDocumentPosition(item) & Node.DOCUMENT_POSITION_FOLLOWING)) return;
              if (nextHead && !(nextHead.compareDocumentPosition(item) & Node.DOCUMENT_POSITION_PRECEDING)) return;
              var link = item.querySelector('a[href*="/contents/"], a[href*="/set/"]');
              if (!link) return;
              var href = absUrl(link.getAttribute('href') || '');
              if (!href || seen[href]) return;
              seen[href] = true;

              var bg = '';
              var thumb = item.querySelector('[style*="background-image"]');
              if (thumb) {
                var m = (thumb.style.backgroundImage || '').match(/url\(['"]?(.*?)['"]?\)/);
                if (m && m[1]) bg = m[1];
              }
              if (!bg) {
                var img = item.querySelector('img');
                if (img) bg = img.getAttribute('data-src') || img.getAttribute('data-lazy') || img.getAttribute('data-original') || img.getAttribute('src') || '';
              }
              if (bg.indexOf('data:') === 0) bg = '';
              if (bg) bg = absUrl(bg);

              var tEl = item.querySelector('h3, h4, .ttl-xs, .content-title, .content-info-box');
              var title = cleanHistoryTitle(tEl ? tEl.textContent : item.textContent);
              if (!title) title = 'Stardom World Video';
              out.push({ href: href, title: title, bgUrl: bg });
            });
            return out.slice(0, limit);
          }

          var HISTORY_RE = /viewing history|視聴履歴|閲覧履歴|履歴/i;
          var FAVORITES_RE = /favorites list|favourites list|お気に入り/i;

          // The two account rows sit right under the first row ("NEW"): Recently Watched, then Favorites.
          // Their last-known contents are kept on the device and drawn at once with the page, then refreshed
          // from the site in the background, so they are in place from the first paint on every visit
          // after the first and nothing jumps when the fresh copy arrives.
          // 2.77.0: was 'tvHomeRowsV1', the same name as the menu's Home list, so each overwrote the other.
          var CACHE_KEY = 'tvHomeAcctV1';
          function readCache() {
            try { return JSON.parse(localStorage.getItem(CACHE_KEY) || '{}') || {}; } catch (e) { return {}; }
          }
          function writeCache(key, val) {
            try {
              var c = readCache();
              if (val) c[key] = val; else delete c[key];
              localStorage.setItem(CACHE_KEY, JSON.stringify(c));
            } catch (e) {}
          }
          function clearCache() {
            try { localStorage.removeItem(CACHE_KEY); } catch (e) {}
          }

          // Runs a change to the page and, if the highlighted card moved because of it, scrolls by the same
          // amount so the card stays where the viewer's eyes are.
          function keepFocusStill(change) {
            var ae = document.activeElement;
            var tracked = !!(ae && ae !== document.body && ae.getBoundingClientRect);
            var t0 = tracked ? ae.getBoundingClientRect().top : 0;
            change();
            if (tracked && document.body.contains(ae)) {
              var d = ae.getBoundingClientRect().top - t0;
              if (Math.abs(d) > 1) {
                try { window.scrollBy({ top: d, left: 0, behavior: 'instant' }); } catch (e) { window.scrollBy(0, d); }
              }
            }
          }

          function rowHtml(rowTitle, items, showAllHref, showAllLabel, css) {
            var html = '<h2 tabindex="-1" style="display:flex !important; align-items:center; color:#ffffff !important; font-family:Arial,Helvetica,sans-serif !important; font-size:22px; line-height:1.2; margin:0 0 14px 0; font-weight:700 !important; outline:none !important; user-select:none !important;"><span style="display:block; flex:0 0 auto; width:8px; height:26px; background:#F4C242; margin-right:12px;"></span><span class="notranslate" translate="no">' + escHtml(rowTitle) + '</span></h2>' +
              '<div class="tv-grid-row" style="display:flex; flex-direction:row; gap:24px; overflow-x:auto; scroll-behavior:smooth; padding:12px 10px; margin:0 -10px;">';
            items.forEach(function(item) {
              var bgStyle = item.bgUrl ? 'background-image:url(' + escHtml(window.__tvThumb ? window.__tvThumb(item.bgUrl) : item.bgUrl) + ');' : '';
              html += '<a class="tv-card" tabindex="0" href="' + escHtml(item.href) + '" style="' + css.card + '"><div style="' + css.img + ' ' + bgStyle + '"></div><div style="' + css.title + '">' + escHtml(item.title) + '</div></a>';
            });
            if (showAllHref) {
              html += '<a class="tv-card notranslate" tabindex="0" href="' + escHtml(showAllHref) + '" style="flex:0 0 calc(25% - 18px); max-width:calc(25% - 18px); box-sizing:border-box; border-radius:8px; background:#11171E; border:2px solid #2a323c; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:10px; text-decoration:none; cursor:pointer; color:#ffffff; font-family:Arial,Helvetica,sans-serif; font-size:24px; font-weight:bold; min-height:165px;"><span>' + escHtml(showAllLabel) + '</span><span style="color:#F4C242; font-size:34px; line-height:1;">&#8594;</span></a>';
            }
            return html + '</div>';
          }

          // Adds, updates or removes one account row. Recently Watched goes straight under the first row and
          // Favorites under Recently Watched, whichever finishes first.
          function upsertRow(id, rowTitle, items, showAllHref, showAllLabel, css) {
            var existing = document.getElementById(id);
            if (!items.length) {
              if (existing && existing.parentNode) keepFocusStill(function() { existing.parentNode.removeChild(existing); });
              return;
            }
            var html = rowHtml(rowTitle, items, showAllHref, showAllLabel, css);
            if (existing) {
              if (existing.dataset.tvSig === html) return;
              if (existing.contains(document.activeElement)) return;   // don't pull the card from under the remote
              keepFocusStill(function() { existing.innerHTML = html; });
              existing.dataset.tvSig = html;
              return;
            }
            var first = document.querySelector('#tv-test-grid .tv-grid-row:not(#tv-live-row)');
            if (!first || !first.parentElement || !first.parentElement.parentNode) return;
            var firstWrap = first.parentElement;
            // Row order under the first row: Recently Watched, Favorites.
            var ORDER = ['tv-recent-row', 'tv-watchlater-row'];
            var after = firstWrap;
            for (var oi = ORDER.indexOf(id) - 1; oi >= 0; oi--) {
              var prev = document.getElementById(ORDER[oi]);
              if (prev) { after = prev; break; }
            }
            var wrap = document.createElement('div');
            wrap.id = id;
            wrap.style.cssText = 'margin-bottom:35px;';
            wrap.innerHTML = html;
            wrap.dataset.tvSig = html;
            keepFocusStill(function() { after.parentNode.insertBefore(wrap, after.nextSibling); });
          }

          // Reads a page of the site that draws its list with script: opens it invisibly, waits until the
          // list has stopped growing, hands over what it found and removes it again.
          function readViaFrame(url, headRe, limit, done) {
            var frame = document.createElement('iframe');
            frame.src = url;
            frame.setAttribute('aria-hidden', 'true');
            frame.tabIndex = -1;
            frame.style.cssText = 'position:absolute; left:-9999px; top:0; width:1280px; height:900px; border:0; visibility:hidden;';
            document.body.appendChild(frame);
            var tries = 0, last = -1, steady = 0;
            var timer = setInterval(function() {
              tries++;
              var doc = null, items = [];
              try { doc = frame.contentDocument; items = extractList(doc, headRe, limit); } catch (e) {}
              if (items.length && items.length === last) steady++; else steady = 0;
              last = items.length;
              if (steady >= 2 || tries > 24) {
                clearInterval(timer);
                var more = false;
                try { more = !!(doc && doc.querySelector('a[rel="next"], .pagination .page-item:not(.disabled):not(.active)')); } catch (e) {}
                try { frame.parentNode.removeChild(frame); } catch (e) {}
                done(items, more);
              }
            }, 500);
          }

          function isJa() { return document.cookie.indexOf('googtrans=/ja/ja') !== -1; }
          var FAV_URL = 'https://www.stardom-world.com/mypage/favorites';

          function showRecent(items, css) {
            upsertRow('tv-recent-row', isJa() ? '最近視聴した動画' : 'Recently Watched', items,
              'https://www.stardom-world.com/mypage?tvrecent=1', isJa() ? 'すべて見る' : 'View All', css);
          }
          // The row under Recently Watched is the app's own Watch Later list (kept on this device, no request).
          function showWatchLater(css, hide) {
            var items = [];
            if (!hide) {
              try {
                var wl = (JSON.parse(localStorage.getItem('tvFavV1') || '{}') || {}).later || [];
                items = wl.slice(0, 12).map(function(x) { return { href: x.href, title: x.title, bgUrl: x.bg || '' }; });
              } catch (e) { items = []; }
            }
            upsertRow('tv-watchlater-row', isJa() ? 'あとで見る' : 'Watch Later', items,
              'https://www.stardom-world.com/mypage?tvfav=later', isJa() ? 'すべて見る' : 'View All', css);
          }

          // Called as soon as the grid exists: draws the saved copies straight away, then refreshes them.
          function startAccountRows(cardCss, imgCss, titleCss) {
            var css = { card: cardCss, img: imgCss, title: titleCss };
            var c = readCache();
            if (c.recent && c.recent.length) showRecent(c.recent, css);
            showWatchLater(css, false);
            if (c.fav) writeCache('fav', null);
            // Most Watched / Most Favorited are no longer drawn on the home page: forget their saved copies.
            try { localStorage.removeItem('tvMostWatchedV1'); localStorage.removeItem('tvMostFavoritedV1'); } catch (e) {}
            loadRecentlyWatched(css);
          }

          // 3.4.0: the saved row is still right when no video page was opened since it was read and it is under 30 min old.
          // Then the home page skips My page (a full site page read, sometimes loaded in a hidden frame) on that visit.
          function recentStillFresh() {
            try {
              var c = readCache(), at = Number(localStorage.getItem('tvRecentAt') || 0);
              return !!(c.recent && c.recent.length) && localStorage.getItem('tvRecentDirty') !== '1' && Date.now() - at < 30 * 60000;
            } catch (e) { return false; }
          }
          function recentRead() { try { localStorage.setItem('tvRecentAt', String(Date.now())); localStorage.removeItem('tvRecentDirty'); } catch (e) {} }
          function loadRecentlyWatched(css) {
            if (window.__tvRecentLoading) return;
            window.__tvRecentLoading = true;
            // Builds with the private sheet (2.72.0): from the sheet, no request to the site. My page only if the sheet
            // can't answer.
            if (window.__tvRecent && window.__tvRecent.on) {
              window.__tvRecent.get(function(list) {
                if (list) {
                  var l12 = list.slice(0, 12).map(function(x) { return { href: x.href, title: x.title, bgUrl: x.bgUrl }; });
                  writeCache('recent', l12.length ? l12 : null);
                  showRecent(l12, css);
                } else loadRecentFromSite(css);
              });
              return;
            }
            if (recentStillFresh()) return;
            // 3.4.0: asked once the page has settled, so it doesn't compete with drawing the first screenful
            setTimeout(function() { loadRecentFromSite(css); }, 2500);
          }
          function loadRecentFromSite(css) {

            (window.__tvFetch || fetch)('/mypage', { credentials: 'include' })
              .then(function(res) {
                if (!res.ok || (res.redirected && /login|sign_in|signin/.test(res.url))) return null;
                return res.text();
              })
              .then(function(html) {
                var doc = html ? new DOMParser().parseFromString(html, 'text/html') : null;
                if (!doc || doc.querySelector('input[type="password"]')) {
                  // Signed out: forget what was saved and show nothing.
                  clearCache();
                  showRecent([], css);
                  showWatchLater(css, true);
                  return;
                }
                var items = extractList(doc, HISTORY_RE, 12);
                var finish = function(list) { writeCache('recent', list.length ? list : null); recentRead(); showRecent(list, css); };
                if (items.length) finish(items);
                else if (!/viewing history|視聴履歴|閲覧履歴/i.test(html)) {
                  // The heading is missing from the plain page: it may be drawn by script.
                  readViaFrame('/mypage', HISTORY_RE, 12, function(list) { finish(list); });
                } else {
                  finish([]);   // heading present, no videos yet: nothing is shown
                }
              })
              .catch(function() {});
          }

          if (!window.__tvGridNavHandlerAttached) {
            window.__tvGridNavHandlerAttached = true;

            // Return to top click handler
            document.addEventListener('click', function(e) {
              if (e.target && e.target.id === 'tv-return-to-top-btn') {
                e.preventDefault();
                window.scrollTo({ top: 0, behavior: 'smooth' });
                var firstHeader = document.querySelector('form.form-inline input[type="submit"], #tv-section-select, #tv-fav-header-btn');
                if (firstHeader) firstHeader.focus();
              }
            }, true);

            document.addEventListener('keydown', function(e) {
              var active = document.activeElement;
              if (!active) return;

              // Return to Top button navigation
              if (active.id === 'tv-return-to-top-btn') {
                if (e.keyCode === 13 || e.key === 'Enter') {
                  e.preventDefault();
                  window.scrollTo({ top: 0, behavior: 'smooth' });
                  var firstHeader = document.querySelector('form.form-inline input[type="submit"], #tv-section-select, #tv-fav-header-btn');
                  if (firstHeader) firstHeader.focus();
                  return;
                }
                if (e.keyCode === 38 || e.key === 'ArrowUp') {
                  e.preventDefault();
                  e.stopPropagation();
                  var allRows = Array.from(document.querySelectorAll('.tv-grid-row'));
                  if (allRows.length > 0) {
                    var lastRow = allRows[allRows.length - 1];
                    var lastRowCards = Array.from(lastRow.querySelectorAll('.tv-card'));
                    if (lastRowCards.length > 0) {
                      var targetLast = lastRowCards[0];
                      targetLast.focus();
                      targetLast.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
                    }
                  }
                  return;
                }
              }

              // A. Navigation on Hero Banner (.tv-hero-card)
              if (active.classList.contains('tv-hero-card')) {
                if (e.keyCode === 37 || e.key === 'ArrowLeft' || e.keyCode === 39 || e.key === 'ArrowRight') {
                  var heroSlides = window.__tvHeroSlides || [];
                  if (heroSlides.length > 1) {
                    e.preventDefault();
                    e.stopPropagation();
                    window.__tvHeroPausedUntil = Date.now() + 8000;
                    showHeroSlide((window.__tvHeroIdx || 0) + ((e.keyCode === 37 || e.key === 'ArrowLeft') ? -1 : 1));
                    return;
                  }
                }

                if (e.keyCode === 40 || e.key === 'ArrowDown') {
                  var row1Card = document.querySelector('.tv-grid-row .tv-card');
                  if (row1Card) {
                    e.preventDefault();
                    e.stopPropagation();
                    row1Card.focus();
                    row1Card.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
                    return;
                  }
                }

                if (e.keyCode === 38 || e.key === 'ArrowUp') {
                  var searchBtn = document.querySelector('form.form-inline input[type="submit"], .input-group input[type="submit"], #tv-section-select, #tv-fav-header-btn');
                  if (searchBtn) {
                    e.preventDefault();
                    e.stopPropagation();
                    searchBtn.focus();
                    return;
                  }
                }
              }

              // B. Navigation from Header Items -> Down to Hero Banner
              var inHeader = active.closest('header, .box-header, #tv-header-flex-wrapper, form.form-inline, .nav-inner');
              if (inHeader && (e.keyCode === 40 || e.key === 'ArrowDown')) {
                var heroCard = document.querySelector('.tv-hero-card');
                if (heroCard) {
                  e.preventDefault();
                  e.stopPropagation();
                  heroCard.focus();
                  heroCard.scrollIntoView({ behavior: 'smooth', block: 'center' });
                  return;
                } else {
                  var firstVideo = document.querySelector('.tv-grid-row .tv-card');
                  if (firstVideo) {
                    e.preventDefault();
                    e.stopPropagation();
                    firstVideo.focus();
                    firstVideo.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
                    return;
                  }
                }
              }

              // C. Grid Row Navigation (.tv-card)
              if (!active.classList.contains('tv-card')) return;

              var currentRowDiv = active.closest('.tv-grid-row');
              if (!currentRowDiv) return;

              var allRows = Array.from(document.querySelectorAll('.tv-grid-row'));
              var rowIndex = allRows.indexOf(currentRowDiv);

              var rowCards = Array.from(currentRowDiv.querySelectorAll('.tv-card'));
              var colIndex = rowCards.indexOf(active);

              // 1. Right Arrow -> Next Card
              if (e.keyCode === 39 || e.key === 'ArrowRight') {
                e.preventDefault();
                e.stopPropagation();
                var nextIndex = (colIndex < rowCards.length - 1) ? colIndex + 1 : 0;
                var nextCard = rowCards[nextIndex];
                nextCard.focus();
                nextCard.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'center' });
              }

              // 2. Left Arrow -> Previous Card
              if (e.keyCode === 37 || e.key === 'ArrowLeft') {
                e.preventDefault();
                e.stopPropagation();
                var prevIndex = (colIndex > 0) ? colIndex - 1 : rowCards.length - 1;
                var prevCard = rowCards[prevIndex];
                prevCard.focus();
                prevCard.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'center' });
              }

              // 3. Down Arrow -> Same Column in Next Row
              if (e.keyCode === 40 || e.key === 'ArrowDown') {
                if (rowIndex >= 0 && rowIndex < allRows.length - 1) {
                  e.preventDefault();
                  e.stopPropagation();
                  var nextRowCards = Array.from(allRows[rowIndex + 1].querySelectorAll('.tv-card'));
                  var targetCol = Math.min(colIndex, nextRowCards.length - 1);
                  if (nextRowCards[targetCol]) {
                    nextRowCards[targetCol].focus();
                    nextRowCards[targetCol].scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
                  }
                } else if (rowIndex === allRows.length - 1) {
                  var topBtn = document.getElementById('tv-return-to-top-btn');
                  if (topBtn) {
                    e.preventDefault();
                    e.stopPropagation();
                    topBtn.focus();
                    topBtn.scrollIntoView({ behavior: 'smooth', block: 'center' });
                  }
                }
              }

              // 4. Up Arrow -> Same Column in Previous Row OR Hero Banner
              if (e.keyCode === 38 || e.key === 'ArrowUp') {
                if (rowIndex > 0) {
                  e.preventDefault();
                  e.stopPropagation();
                  var prevRowCards = Array.from(allRows[rowIndex - 1].querySelectorAll('.tv-card'));
                  var targetColPrev = Math.min(colIndex, prevRowCards.length - 1);
                  if (prevRowCards[targetColPrev]) {
                    prevRowCards[targetColPrev].focus();
                    prevRowCards[targetColPrev].scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
                  }
                } else if (rowIndex === 0) {
                  var heroTarget = document.querySelector('.tv-hero-card');
                  if (heroTarget) {
                    e.preventDefault();
                    e.stopPropagation();
                    heroTarget.focus();
                    heroTarget.scrollIntoView({ behavior: 'smooth', block: 'center' });
                  } else {
                    var headerTarget = document.querySelector('form.form-inline input[type="submit"], #tv-section-select, #tv-fav-header-btn');
                    if (headerTarget) {
                      e.preventDefault();
                      e.stopPropagation();
                      headerTarget.focus();
                    }
                  }
                }
              }
            }, true);
          }

          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', renderCustomTvGrid);
          } else {
            renderCustomTvGrid();
          }
          setInterval(function() { if (window.__tvRest && window.__tvRest()) return; renderCustomTvGrid(); updateHero(); styleSubPageTextBoxes(); sanitizeSubPageTitles(); }, 1000);
        })();
    """.trimIndent()

    // PPV shows are sold and streamed by Stagecrowd, a different site: none of the Stardom World scripts run there.
    // True from the moment a Stagecrowd page opens until a Stardom World page does. Inside it, a page on any other
    // site (the card-security check of a bank, say) is treated like Stagecrowd's own: no certificate leniency, none
    // of the Stardom World scripts, and the same top bar showing whose page it is.
    private var ppvSession = false

    private fun isSiteHost(url: String?): Boolean = try {
        val h = android.net.Uri.parse(url ?: "").host ?: ""
        h == "stardom-world.com" || h.endsWith(".stardom-world.com")
    } catch (_: Exception) { false }

    private fun isPpvFlow(url: String?): Boolean =
        isPpvHost(url) || (ppvSession && url != null && url.startsWith("http") && !isSiteHost(url))

    private fun isPpvHost(url: String?): Boolean = try {
        val h = android.net.Uri.parse(url ?: "").host ?: ""
        h == "stagecrowd.live" || h.endsWith(".stagecrowd.live")
    } catch (_: Exception) { false }

    // Stagecrowd pages: leave their site and return to the show, however many of their pages (home, sign-in,
    // player) were opened on the way.
    private fun leavePpv() {
        val hist = webView.copyBackForwardList()
        var i = hist.currentIndex - 1
        while (i >= 0 && isPpvFlow(hist.getItemAtIndex(i).url)) i--
        if (i >= 0) webView.goBackOrForward(i - hist.currentIndex) else webView.loadUrl(START_URL)
    }

    private var ppvBar: android.widget.LinearLayout? = null
    private var ppvBarHost: android.widget.TextView? = null

    // A thin bar of ours along the top of a Stagecrowd page: what Back does, and whose page it is (secure or not).
    private fun updatePpvBar(url: String?) {
        if (!isPpvFlow(url)) {
            ppvBar?.visibility = View.GONE
            return
        }
        var bar = ppvBar
        if (bar == null) {
            bar = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(0xFF10151C.toInt())
                setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), (8 * density).toInt())
                isFocusable = false
            }
            val back = android.widget.TextView(this).apply {
                text = tr("\u25C0  Back returns to the show", "\u25C0  戻るで番組に戻ります")
                setTextColor(0xFFF4C242.toInt())
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val sp = android.view.View(this)
            val host = android.widget.TextView(this).apply {
                setTextColor(0xFFC9D2DC.toInt())
                textSize = 14f
            }
            bar.addView(back, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            bar.addView(sp, android.widget.LinearLayout.LayoutParams(0, 1, 1f))
            bar.addView(host, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            ppvBar = bar
            ppvBarHost = host
        }
        val u = android.net.Uri.parse(url ?: "")
        ppvBarHost?.text = (if (u.scheme == "https") "\uD83D\uDD12 " else "\u26A0 not secure  ") + (u.host ?: "")
        bar.visibility = View.VISIBLE
        root.bringChildToFront(bar)
    }

    // Error tracking (Metrics.kt): reports script errors to AndroidHost.reportJsError. Metrics keeps only the
    // app's own injected scripts' errors; at most 10 are passed on per page.
    private val errorHookJs = """
        (function(){
          if (window.__tvErrHook) return; window.__tvErrHook = 1;
          var H = window.AndroidHost; if (!H || !H.reportJsError) return;
          var n = 0;
          function send(kind, msg, src, line, col, stack) {
            if (n >= 10) return; n++;
            try { H.reportJsError(String(kind), String(msg || ''), String(src || ''), line | 0, col | 0, String(stack || '')); } catch (e) {}
          }
          window.addEventListener('error', function(e) {
            if (!(e instanceof ErrorEvent)) return;   // an image or script that failed to load, not a script error
            send('error', e.message, e.filename, e.lineno, e.colno, e.error && e.error.stack);
          }, true);
          window.addEventListener('unhandledrejection', function(e) {
            var r = e && e.reason;
            send('unhandledrejection', r && r.message ? (r.name ? r.name + ': ' : '') + r.message : String(r), '', 0, 0, r && r.stack);
          });
        })();
    """

    private fun pPathEarly(view: WebView): String = try { android.net.Uri.parse(view.url ?: "").path ?: "" } catch (_: Exception) { "" }

    // 3.6.11: the scripts normally go in when the page first shows (onPageCommitVisible). When that never comes, they
    // waited for the whole page, pictures and all (onPageFinished: a home page's scripts started 7.6 s in, its HTML had
    // arrived at 1.2 s). Now, from the start of each load, the app looks every 200 ms (for at most 15 s) and puts them in
    // as soon as the page has been read through (readyState past "loading") if they aren't in yet.
    private var loadGen = 0
    private var injectedGen = -1
    private var probeSent = 0
    private var probeGot = 0
    private var probeFirst = ""
    private var probeLast = ""
    private fun watchForRead(view: WebView, url: String?) {
        val gen = ++loadGen
        if (url == null) return
        val t0 = SystemClock.uptimeMillis()
        // 3.6.14: the answer as three letters (page_ready inj_probe): readyState l/i/c, scripts in 1/0, address matches 1/0
        val probe = "document.readyState.charAt(0)+(window.__tvInjectedAll===true?'1':'0')+(location.href===" + org.json.JSONObject.quote(url) + "?'1':'0')"
        probeSent = 0; probeGot = 0; probeFirst = ""; probeLast = ""
        var tick: Runnable? = null
        tick = Runnable {
            if (gen != loadGen || injectedGen == gen || rendererDead || SystemClock.uptimeMillis() - t0 > 15000) return@Runnable
            probeSent++
            view.evaluateJavascript(probe) { raw ->
                if (gen != loadGen) return@evaluateJavascript
                val r = (raw ?: "").trim('"')
                if (r.length == 3) { probeGot++; if (probeFirst.isEmpty()) probeFirst = r; probeLast = r }
                if (injectedGen != gen && !rendererDead) {
                    if (r.length == 3 && r[0] != 'l' && r[1] == '0' && r[2] == '1') { view.evaluateJavascript("window.__tvInjBy='read'", null); injectPageScripts(view) }
                    else tick?.let { handler.postDelayed(it, 200) }
                }
            }
        }
        handler.postDelayed(tick!!, 200)
    }
    // On the home page, the site's own banner and rows (which the app replaces with its own grid) are hidden by CSS
    // (3.5.0: a small style of its own, first of all the app's scripts).
    private val HOME_EARLY_JS =
        "(function(){var p=location.pathname;if(p==='/'||p==='/index.html'||p===''){var d=document.documentElement;d.classList.add('tv-home');" +
            "if(!document.getElementById('tv-home-early')){var s=document.createElement('style');s.id='tv-home-early';" +
            "s.textContent='html.tv-home .content-list,html.tv-home .box-section,html.tv-home .main-visual,html.tv-home .slider-inner,html.tv-home .box-main-visual,html.tv-home .container.box-main,html.tv-home .news-wrap{display:none !important;}';" +
            "(document.head||d).appendChild(s);if(window.__tvEarlyAt==null)window.__tvEarlyAt=performance.now();}}})();"
    // 3.6.16: the WebView runs that style at the start of every Stardom page, before the site's page is read (document-start
    // scripts, androidx.webkit), where it can. The site's own code then sets up its home rows already hidden (its jQuery work
    // took up to 1.9 s with them showing) and their pictures aren't asked for. Elsewhere it goes in with the app's scripts,
    // as before. page_ready early_ms: when it went in.
    private fun homeEarlyAtStart(view: WebView) {
        try {
            if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) return
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, HOME_EARLY_JS, setOf("https://stardom-world.com", "https://www.stardom-world.com"))
        } catch (_: Throwable) {}
    }
    private fun injectPageScripts(view: WebView) {
        injectedGen = loadGen
        // 3.6.14: what watchForRead's checks saw before the scripts went in: "sent/answered:first:last" (page_ready inj_probe)
        view.evaluateJavascript("if(window.__tvProbe==null)window.__tvProbe='" + probeSent + "/" + probeGot + ":" + probeFirst.filter { it.isLetterOrDigit() } + ":" + probeLast.filter { it.isLetterOrDigit() } + "';", null)
        // 3.5.0: when the first of this page's scripts ran (the last one notes how long they all took: page_ready inj_ms)
        // 3.6.3: with usage numbers on, each script below is followed by a lap mark, so page_ready can name the slowest
        // ones (inj_top). Each mark is the time since the one before it: how long that script took to run.
        // 3.6.11: each script now carries its own start mark (in the same evaluation), so a lap is that script's own time;
        // the site's work that runs between two scripts is added up apart (page_ready inj_gap). It used to land on the
        // script before it (a cold start's styles showed 1.5 s, 0.18 s warm).
        val laps = metrics.enabled
        view.evaluateJavascript(
            "if(window.__tvInjT0==null){window.__tvInjT0=performance.now();" +
                (if (laps) "window.__tvLaps=[];window.__tvLapT=window.__tvInjT0;window.__tvLapGap=0;window.__tvLap=function(n){if(window.__tvInjMs!=null)return;var t=performance.now(),s=window.__tvLapS;if(s==null||s<window.__tvLapT)s=window.__tvLapT;window.__tvLapGap+=s-window.__tvLapT;window.__tvLaps.push([n,t-s]);window.__tvLapT=t;window.__tvLapS=null;};window.__tvSubs=[];window.__tvSub=function(n){var t=performance.now();window.__tvSubs.push([n,t-(window.__tvSubT||t)]);window.__tvSubT=t;};" else "") +
                "}",
            null
        )
        fun ev(label: String, js: String) {
            if (laps) view.evaluateJavascript("window.__tvLapS=performance.now();\n" + js + "\n;window.__tvLap&&window.__tvLap('" + label + "')", null)
            else view.evaluateJavascript(js, null)
        }
        if (metrics.enabled) view.evaluateJavascript(errorHookJs, null)
        // On the home page, the site's own banner and rows (which the app replaces with its own grid) are hidden by CSS.
        // 3.5.0: first of all, with its own small style, instead of waiting for the app's style sheet at the end of this
        // list (about 1 MB of script later), so the hidden rows' hundred-odd thumbnails mostly aren't asked for.
        // 3.6.16: where the WebView can, the same style already went in before the site's page was read (homeEarlyAtStart)
        if (!isPpvFlow(view.url)) view.evaluateJavascript(HOME_EARLY_JS, null)
        ev("keepawake", assetText("keepawake.js"))
        // Rest check for the app's layout timers (2.74.0): window.__tvRest() is true while the page can't be seen (the app
        // is in the background, or a video is full screen over it), and those timers skip their work then.
        view.evaluateJavascript("if(!window.__tvRest){window.__tvRest=function(){return document.hidden||window.__tvFs===true;};}", null)
        // 3.5.0: the TV-size thumbnail. Cards show about 330 px wide (about 440 screen pixels on a 1080p TV), and the site
        // also serves each 960 x 540 thumbnail at 640 x 360: half the download and under half the memory once drawn. Used
        // where the app sets card pictures (StarScope rows, team and title histories, the home rows). Screens wider than
        // 1920 pixels keep 960 x 540.
        view.evaluateJavascript(
            if (resources.displayMetrics.widthPixels <= 1920)
                "if(!window.__tvThumb){window.__tvThumb=function(u){return typeof u==='string'?u.replace('/thumbnail/960x540/','/thumbnail/640x360/'):u;};}"
            else "if(!window.__tvThumb){window.__tvThumb=function(u){return u;};}",
            null
        )
        // Before every script that asks the site for a page: the shared request gate (assets/sitegate.js, 2.69.0).
        if (!isPpvFlow(view.url)) ev("sitegate", assetText("sitegate.js"))
        // 3.1.0: the one shared reader of the StarScope list (before every script that reads it).
        if (!isPpvFlow(view.url)) ev("scopestore", assetText("scopestore.js"))
        // The page-ready report for the transition screen (2.70.0). The page keeps the number of the visit it belongs to.
        if (!isPpvFlow(view.url)) {
            view.evaluateJavascript("if(window.__tvNavSeq==null)window.__tvNavSeq=" + navSeq + ";", null)
            ev("pageready", assetText("pageready.js"))
            ev("shelllearn", assetText("shelllearn.js"))
            ev("recentsheet", assetText("recentsheet.js"))
        }
        if (isPpvFlow(view.url)) {
            ev("baricons", assetText("baricons.js"))
            ev("ppv_host", assetText("ppv_host.js"))
            view.evaluateJavascript("window.__tvInjectedAll = true;", null)
            return
        }
        // The page's address, for the page-only scripts below (3.1.0; 3.6.0: more of them).
        val pu = try { android.net.Uri.parse(view.url ?: "") } catch (_: Exception) { null }
        val pPath = pu?.path ?: ""
        val pQuery = pu?.encodedQuery ?: ""
        fun q(name: String) = Regex("(^|&)$name=").containsMatchIn(pQuery)
        val onSearch = pPath.startsWith("/contents/search")
        val onCategory = pPath.startsWith("/contents/category/")
        ev("viewport", viewportJs())
        ev("hideTranslate", hideTranslateJs)
        ev("translate", translateJs)
        ev("header", headerJs)
        ev("auth", authJs)
        ev("loginPage", loginPageJs())
        ev("cookieBanner", cookieBannerJs())
        // 3.6.0: these page-only scripts go only into the addresses they check for themselves first thing (each returned at
        // once anywhere else, before doing or sharing anything), so the rest of the pages skip reading them.
        if (onSearch && q("tvfaction")) ev("faction", factionJs)
        // toprated.js: the match icons (menu) and the shared rows (Eras page) go everywhere; its page only to /mypage?tvtop=
        ev("toprated",
            if (pPath == "/mypage" && q("tvtop")) assetText("toprated.js")
            else assetHead("toprated.js", "  if (!Q || !Q.get('tvtop')) return;")
        )
        ev("yearUrl", yearUrlJs)   // before the Years menu and the Eras page, which link years with it
        if (onSearch && q("tvera")) {
            ev("eranew", assetText("eranew.js"))   // 2.109.0: the StarScope version of an era (read by eraJs only)
            ev("era", eraJs)
        }
        if (pPath == "/mypage" && q("tvrecent")) ev("recentPage", recentPageJs)
        if (onSearch || onCategory) ev("filterBar", filterBarJs)   // searches, the year and title categories
        if (onCategory || (onSearch && q("tvev"))) ev("eventBar", eventBarJs)
        ev("infiniteScroll", infiniteScrollJs)
        ev("setorder", assetText("setorder.js"))
        ev("redirectToFirstMatch", redirectToFirstMatchJs)
        ev("reverseFirstCarousel", reverseFirstCarouselJs)
        ev("pageFullyLoaded", pageFullyLoadedJs)
        // First, so its key handler runs before every other one on the page.
        if (scopeLogOn()) ev("indexpanel", assetText("indexpanel.js"))   // StarScope logging: your build (2.76.0)
        if (BuildConfig.SHOW_POSTERS) ev("starback", assetText("starback.js"))
        // StarScope cards, Shows and player: every build (2.76.0). They stay out of sight unless scopeOn() says yes.
        ev("bgstatus", assetText("bgstatus.js"))   // 2.124.0: the background activity pill (before starcards.js)
        ev("shownames", assetText("shownames.js"))   // English show names (2.78.2), used by the next two
        ev("starcards", assetText("starcards.js"))
        ev("sitecards", assetText("sitecards.js"))   // 2.126.0: one match card everywhere (your build)
        if (pPathEarly(view) == "/" || pPathEarly(view).isEmpty()) ev("homestats", assetText("homestats.js"))   // 3.2.5: StarScope in numbers at the bottom of home
        // Before the title bar (playerPageJs), so a StarScope video gets its StarScope title straight away.
        ev("scopeplayer", assetText("scopeplayer.js"))
        ev("stage1TestGrid", stage1TestGridJs)
        ev("cardFavoriteToggle", cardFavoriteToggleJs)
        ev("favorites", assetText("favorites.js"))
        // 3.1.0: page-only scripts go only into their own pages (each one used to stop at once everywhere else, but the
        // TV still had to read it on every page).
        if (pPath == "/mypage" && Regex("(^|&)tvch=").containsMatchIn(pQuery)) ev("lineage", assetText("lineage.js"))
        // 3.6.0: teams.js and community.js share a few things with every page (the menu's Tag Teams and Community shelves,
        // My Favorites' team cards); the rest is their own pages. Other pages get just the shared part (assetHead).
        ev("teams",
            if (pPath == "/mypage" && (q("tvteams") || q("tvteam") || q("tvwr"))) assetText("teams.js")
            else assetHead("teams.js", "  if (!Q || (!Q.get('tvteams') && !Q.get('tvteam') && !Q.get('tvwr'))) return;")
        )
        if (pPath == "/contents/search" || (pPath == "/mypage" && Regex("(^|&)tvwr=").containsMatchIn(pQuery))) ev("wrestler", assetText("wrestler.js"))
        else view.evaluateJavascript("window.__tvWrReady = true;", null)
        ev("wrspot", assetText("wrspot.js"))
        ev("community", if (onSearch && q("tvcomm")) assetText("community.js") else assetHead("community.js", "  if (!MODE) return;"))
        ev("listNav", listNavJs)
        ev("homeAnchor", homeAnchorJs)
        ev("sideMenu", sideMenuJs)
        ev("playerPage", playerPageJs)
        ev("relatedRow", relatedRowJs)
        if (BuildConfig.VIDEO_INDEX_DRYRUN) ev("videoindex", assetText("videoindex.js"))
        if (BuildConfig.VIDEO_INDEX_DRYRUN) ev("favsync", assetText("favsync.js"))
        if (scopeLogOn()) ev("scopelink", assetText("scopelink.js"))
        // StarScope card check (2.83.0, assets/cardcheck.js): its own page, /mypage?tvscope=check&set=<id>. After
        // videoindex.js, whose reader it uses on the match pages it fetches.
        if (scopeLogOn()) ev("cardcheck", assetText("cardcheck.js"))
        // Ask StarScope (3.2.0, assets/askscope.js): its own page, /mypage?tvask=1 (&q= once a question has been asked).
        if (askOn() && pPath == "/mypage" && Regex("(^|&)tvask=").containsMatchIn(pQuery)) ev("askscope", assetText("askscope.js"))
        ev("baricons", assetText("baricons.js"))
        ev("playerBar", playerBarJs)
        ev("hideBodySearch", hideBodySearchJs)
        if (Regex("^/set/[0-9]+/contents/[0-9]+").containsMatchIn(pPath)) ev("setcard", assetText("setcard.js"))
        ev("autoFullScreen", autoFullScreenJs)
        ev("playerNav", playerNavJs)
        ev("autoNext", autoNextJs)
        ev("playerControls", playerControlsJs)
        injectCustomTvStyles(view, laps)   // 3.6.14: its start mark goes in with it (3.6.12's separate one also caught the site's work)
        if (laps) view.evaluateJavascript("window.__tvLap&&window.__tvLap('styles')", null)
        ev("fireTvLite", fireTvLiteJs)   // 3.1.0: the gold focus without its glow (every TV since 3.1.1)
        if (!cursorMode) ev("focus", focusJs)
        // Every script above is in this page now (2.73.0): onPageFinished then skips the second round.
        // 3.6.13: then what was kept for this moment (the header's first pass, the live tiles), each in its own turn
        view.evaluateJavascript("window.__tvInjectedAll = true;if(window.__tvInjMs==null&&window.__tvInjT0!=null)window.__tvInjMs=performance.now()-window.__tvInjT0;" +
            "(function(){var q=window.__tvAfterInject;window.__tvAfterInject=null;(q||[]).forEach(function(f){setTimeout(function(){try{f();}catch(e){}},0);});})();", null)
    }

    // ------------------------------------------------------- player controls auto-hide

    private val CONTROLS_IDLE_MS = 8000L

    // (Re)starts the 8 second countdown after which the player's control overlay is put away.
    private fun armControlsIdleTimer() {
        handler.removeCallbacks(hideControlsRunnable)
        if (playerFocused && !fullScreenActive()) {
            handler.postDelayed(hideControlsRunnable, CONTROLS_IDLE_MS)
        }
    }

    private fun hidePlayerControls() {
        if (!fullScreenActive()) {
            // Inline player: move keyboard focus off the player so its controls fade away.
            // Pressing OK / Left / Right on the player again brings them back.
            if (playerFocused) {
                webView.evaluateJavascript(
                    "window.__tvHidePlayerControls && window.__tvHidePlayerControls()", null
                )
            }
        } else {
            // Full screen: tell the player the pointer has left so it hides its controls.
            fsPulseRunning = false
            hideFsOverlay()
            handler.removeCallbacks(fsPulse)
            releasePlayerFocus()
            sendFullScreenHover(MotionEvent.ACTION_HOVER_EXIT, 0f, 0f)
        }
    }

    // ---- Full screen: the app drives the player (the player's own keyboard handling is bypassed,
    // so its controls only show when we ask for them and then go away on their own).

    // Full screen: Down opens the app's own button bar (play, skip, mute, captions, quality, speed, exit).
    // The player's own buttons can't be reached from outside its frame, so these drive it instead.
    private var fsControlsMode = false
    private var fsOverlay: android.widget.LinearLayout? = null
    private var fsTimeText: android.widget.TextView? = null
    private var fsProgress: android.widget.ProgressBar? = null
    private var fsBtnPlay: android.widget.TextView? = null
    private var fsBtnMute: android.widget.TextView? = null
    private var fsBtnCc: android.widget.TextView? = null
    private var fsBtnSpeed: android.widget.TextView? = null
    private var fsBtnQuality: android.widget.TextView? = null
    private val fsBtns = LinkedHashMap<String, android.widget.TextView>()
    private val fsIconSpec = HashMap<String, BarIcon>()
    private var barQuality: String = ""
    private var fsDebugView: android.widget.TextView? = null

    // ---- Captions drawn by the app (translated when needed) ----
    private class CcSentence(val start: Double, val end: Double, val text: String, val ja: Boolean)

    private var ccMode = 0            // 0 off, 1 English, 2 Japanese, 3 the player's own captions
    private var ccView: android.widget.TextView? = null
    @Volatile private var ccSentences: List<CcSentence>? = null
    @Volatile private var ccLoading = false
    @Volatile private var ccFailed = false
    private var ccKey = ""
    @Volatile private var ccNow = 0.0
    private val ccCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var ccWorkerRunning = false
    @Volatile private var ccBackoffUntil = 0L
    private var ccTicking = false

    private val fsStatusRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!fsControlsMode) return
            pollFsStatus()
            handler.postDelayed(this, 500)
        }
    }

    // The Star Watcher telescope for the full screen bar (the same drawing as the bar under the player).
    private fun telescopeDrawable(size: Int, body: Int, star: Int): android.graphics.drawable.Drawable {
        val d = object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                c.save()
                c.scale(size / 60f, size / 60f)
                c.translate(0f, 13f)
                c.save()
                c.rotate(-32f, 24f, 20f)
                p.color = body
                c.drawRoundRect(9f, 15f, 33f, 25f, 1.5f, 1.5f, p)
                c.drawRoundRect(3f, 17.5f, 9f, 22.5f, 1f, 1f, p)
                c.drawRect(33f, 12.5f, 40f, 27.5f, p)
                p.color = 0xFF0B1118.toInt()
                c.drawOval(35.5f, 11.5f, 44.5f, 28.5f, p)
                p.color = body
                p.style = android.graphics.Paint.Style.STROKE
                p.strokeWidth = 1.4f
                c.drawOval(35.5f, 11.5f, 44.5f, 28.5f, p)
                c.restore()
                p.strokeWidth = 2.4f
                p.strokeCap = android.graphics.Paint.Cap.ROUND
                c.drawLine(23f, 25f, 14f, 45f, p)
                c.drawLine(25f, 25f, 34f, 45f, p)
                c.drawLine(24f, 25f, 24f, 44f, p)
                p.style = android.graphics.Paint.Style.FILL
                p.color = star
                val s = android.graphics.Path()
                s.moveTo(50.5f, -13f)
                s.quadTo(50.5f, -4.5f, 59f, -4.5f)
                s.quadTo(50.5f, -4.5f, 50.5f, 4f)
                s.quadTo(50.5f, -4.5f, 42f, -4.5f)
                s.quadTo(50.5f, -4.5f, 50.5f, -13f)
                c.drawPath(s, p)
                c.restore()
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }
        d.setBounds(0, 0, size, size)
        return d
    }

    // One full screen bar button: an icon only, no box. White, gold (#F4C242) when focused, grey when not available.
    private fun fsPaintIcon(tv: android.widget.TextView) {
        val id = tv.tag as? String ?: return
        val px = (28 * density).toInt()
        val gold = Color.parseColor("#F4C242")
        val d = if (id == "index") telescopeDrawable((30 * density).toInt(), if (tv.isFocused) gold else Color.WHITE, gold)
        else {
            val b = fsIconSpec[id] ?: barIcon(id, null)
            BarIconDrawable(b, if (tv.isFocused) gold else if (b.off) 0xFF5A6472.toInt() else Color.WHITE, px)
        }
        if (d.intrinsicWidth > 0) d.setBounds(0, 0, d.intrinsicWidth, d.intrinsicHeight)   // the telescope sets its own
        tv.setCompoundDrawables(d, null, null, null)
    }

    private fun fsSetIcon(tv: android.widget.TextView?, id: String, j: org.json.JSONObject?) {
        tv ?: return
        if (id != "index") fsIconSpec[id] = barIcon(id, j)
        tv.contentDescription = if (id == "index") tr("Index this match", "この試合を登録") else barLabel(id, j)
        fsPaintIcon(tv)
    }

    private fun fsButton(id: String, onClick: () -> Unit): android.widget.TextView {
        val tv = android.widget.TextView(this)
        tv.text = ""
        tv.gravity = Gravity.CENTER
        val pad = (8 * density).toInt()
        tv.setPadding(pad, pad, pad, pad)
        tv.background = null
        tv.isFocusable = true
        tv.isClickable = true
        tv.tag = id
        fsSetIcon(tv, id, null)
        tv.setOnFocusChangeListener { _, _ -> fsPaintIcon(tv) }
        tv.setOnClickListener {
            fsDebugView?.visibility = View.GONE
            onClick()
            fullScreenInteraction()
            handler.postDelayed({ pollFsStatus() }, 250)
        }
        return tv
    }

    private fun buildFsOverlay(): android.widget.LinearLayout {
        val o = android.widget.LinearLayout(this)
        o.orientation = android.widget.LinearLayout.VERTICAL
        // Clear at the top, fading to dark behind the controls, so the picture shows through above them (2.59.3).
        o.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0x99000000.toInt(), 0xE0000000.toInt())
        )
        val pad = (28 * density).toInt()
        o.setPadding(pad, (64 * density).toInt(), pad, (14 * density).toInt())

        val hint = android.widget.TextView(this)
        hint.setTextColor(Color.WHITE)
        hint.textSize = 15f
        hint.visibility = View.GONE
        hint.setPadding(0, 0, 0, (10 * density).toInt())
        o.addView(hint)
        fsSkipHint = hint

        // One compact row, like the bar under the picture on the video page: time, progress, buttons.
        val main = android.widget.LinearLayout(this)
        main.orientation = android.widget.LinearLayout.HORIZONTAL
        main.gravity = Gravity.CENTER_VERTICAL

        val time = android.widget.TextView(this)
        time.setTextColor(Color.WHITE)
        time.textSize = 14f
        time.text = "0:00 / 0:00"
        main.addView(
            time,
            android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = (14 * density).toInt() }
        )
        fsTimeText = time

        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 1000
        bar.progressDrawable.setColorFilter(Color.parseColor(BAR_ACCENT), android.graphics.PorterDuff.Mode.SRC_IN)
        main.addView(
            bar,
            android.widget.LinearLayout.LayoutParams(0, (8 * density).toInt(), 1f)
                .apply { rightMargin = (14 * density).toInt() }
        )
        fsProgress = bar

        val row = android.widget.LinearLayout(this)
        row.orientation = android.widget.LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        fun add(b: android.widget.TextView) {
            row.addView(
                b,
                android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = (6 * density).toInt() }
            )
        }
        val ids = barIdList()
        for (id in ids) {
            val b = fsButton(id) { barAction(id) }
            when (id) {
                "play" -> fsBtnPlay = b
                "mute" -> fsBtnMute = b
                "cc" -> fsBtnCc = b
                "quality" -> fsBtnQuality = b
                "speed" -> fsBtnSpeed = b
            }
            fsBtns[id] = b
            add(b)
            // A little more room between the video buttons (previous to next) and the settings.
            if (id == (if ("bell" in ids) "bell" else "next")) (b.layoutParams as android.widget.LinearLayout.LayoutParams).rightMargin = (20 * density).toInt()
        }
        if (PLAYER_TELESCOPE && BuildConfig.VIDEO_INDEX_URL.isNotEmpty() && BuildConfig.VIDEO_INDEX_KEY.isNotEmpty()) {
            val b = fsButton("index") { barAction("index") }
            fsBtns["index"] = b
            add(b)
        }
        main.addView(row)
        o.addView(main)

        // Caption debug panel: only shown after the CC button is pressed.
        val dbg = android.widget.TextView(this)
        dbg.setTextColor(0xFFFFD27A.toInt())
        dbg.textSize = 12f
        dbg.typeface = android.graphics.Typeface.MONOSPACE
        dbg.setPadding(0, (12 * density).toInt(), 0, 0)
        dbg.visibility = View.GONE
        o.addView(dbg)
        fsDebugView = dbg

        o.visibility = View.GONE
        root.addView(
            o,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        fsOverlay = o
        return o
    }

    private fun showFsOverlay() {
        val o = fsOverlay ?: buildFsOverlay()
        // The bar is built once, so the telescope is shown or hidden each time: pay-per-view pages have no Index panel.
        fsBtns["index"]?.visibility = if (isPpvFlow(webView.url)) View.GONE else View.VISIBLE
        // Pay-per-view shows have no previous or next video.
        for (id in listOf("prev", "next", "bell")) fsBtns[id]?.visibility = if (isPpvFlow(webView.url)) View.GONE else View.VISIBLE
        fsControlsMode = true
        // Hide the player's own bar so there is only one set of controls on screen.
        sendFullScreenHover(MotionEvent.ACTION_HOVER_EXIT, 0f, 0f)
        o.visibility = View.VISIBLE
        root.bringChildToFront(o)
        fsBtnPlay?.requestFocus()
        fullScreenInteraction()
        handler.removeCallbacks(fsStatusRunnable)
        handler.post(fsStatusRunnable)
        updateScopeCard()
    }

    private fun hideFsOverlay() {
        fsControlsMode = false
        fsSkipHint?.visibility = View.GONE
        fsDebugView?.visibility = View.GONE
        handler.removeCallbacks(fsStatusRunnable)
        fsOverlay?.visibility = View.GONE
        updateScopeCard()
    }

    // Skip size of the -/+ buttons (shared by the bar under the picture and the full screen bar).
    // Up / Down while one of them is focused steps through the sizes; OK skips by the chosen size.
    private val SKIP_SIZES = intArrayOf(10, 30, 60, 300, 600, 1800)
    @Volatile private var skipIdx = 1   // starts at 30 s

    private fun skipText(sec: Int): String =
        if (sec < 60) tr("${sec}s", "${sec}秒") else tr("${sec / 60}m", "${sec / 60}分")

    private fun skipInfoJson(): String {
        val o = org.json.JSONObject()
        o.put("idx", skipIdx)
        o.put("sizes", org.json.JSONArray(SKIP_SIZES.map { skipText(it) }))
        return o.toString()
    }

    // dir > 0: next larger size, dir < 0: next smaller. Stops at the ends.
    private fun skipStep(dir: Int) {
        skipIdx = (skipIdx + if (dir > 0) 1 else -1).coerceIn(0, SKIP_SIZES.size - 1)
    }

    private var fsSkipHint: android.widget.TextView? = null
    private val fsSkipHintHide = Runnable { fsSkipHint?.visibility = View.GONE }

    private fun showFsSkipHint() {
        val tv = fsSkipHint ?: return
        val sb = android.text.SpannableStringBuilder()
        sb.append(tr("Skip size   ", "スキップ幅   "))
        SKIP_SIZES.forEachIndexed { i, sec ->
            val t = skipText(sec)
            val start = sb.length
            sb.append(if (i == skipIdx) "[ $t ]" else " $t ")
            if (i == skipIdx) {
                sb.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(BAR_ACCENT)), start, sb.length, 0)
                sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, sb.length, 0)
            }
            sb.append("  ")
        }
        tv.text = sb
        tv.visibility = View.VISIBLE
        handler.removeCallbacks(fsSkipHintHide)
        handler.postDelayed(fsSkipHintHide, 2500)
    }

    // ---- StarScope player (2.65.0, private builds) ----
    // The bell button sits after Next. Mode: 0 Off (a Skip entrance offer on the video), 1 Skip entrances (jump to
    // 8 s before the bell), 2 Bell to bell (also Up next at the end mark). Kept on this TV.
    private var bellMode = -1

    private fun scopeOn(): Boolean = scopeReadOn()

    private fun barIdList(): List<String> =
        if (scopeOn()) BAR_IDS.flatMap { if (it == "next") listOf(it, "bell") else listOf(it) } else BAR_IDS

    private fun bellModeNow(): Int {
        if (bellMode < 0) bellMode = getSharedPreferences("player", MODE_PRIVATE).getInt("bellMode", 0).coerceIn(0, 2)
        return bellMode
    }

    private fun bellNames(): List<String> =
        listOf(tr("Off", "オフ"), tr("Skip entrances", "入場をスキップ"), tr("Bell to bell", "ゴングからゴング"))

    private fun bellInfoJson(): String =
        org.json.JSONObject().put("idx", bellModeNow()).put("modes", org.json.JSONArray(bellNames())).toString()

    // dir > 0: the next mode down the list (Down on the remote), dir < 0: up. Stops at the ends.
    private fun bellStep(dir: Int) {
        bellMode = (bellModeNow() + if (dir > 0) 1 else -1).coerceIn(0, 2)
        getSharedPreferences("player", MODE_PRIVATE).edit().putInt("bellMode", bellMode).apply()
    }

    // Repaints the full screen bell after a mode change, keeping whether this video has a bell time.
    private fun fsRepaintBell() {
        val b = fsBtns["bell"] ?: return
        val was = fsIconSpec["bell"]
        val now = barIcon("bell", null)
        fsIconSpec["bell"] = BarIcon(now.k, now.t, now.on, was?.off ?: true)
        b.contentDescription = barLabel("bell", null)
        fsPaintIcon(b)
    }

    private fun showFsBellHint() {
        val tv = fsSkipHint ?: return
        val sb = android.text.SpannableStringBuilder()
        sb.append(tr("Entrances   ", "入場   "))
        bellNames().forEachIndexed { i, t ->
            val start = sb.length
            sb.append(if (i == bellModeNow()) "[ $t ]" else " $t ")
            if (i == bellModeNow()) {
                sb.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(BAR_ACCENT)), start, sb.length, 0)
                sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, sb.length, 0)
            }
            sb.append("  ")
        }
        tv.text = sb
        tv.visibility = View.VISIBLE
        handler.removeCallbacks(fsSkipHintHide)
        handler.postDelayed(fsSkipHintHide, 2500)
    }

    // The card on the video: a native view, so it shows over the full screen picture. The page decides what it says
    // ({eb, title, sub, hint, hintPage, bar 0-1000, pos "left"|"right", page, ok, back}); OK and Back go back to the
    // page as window.__tvScopeKey('ok' | 'back') while the card offers them.
    private var scopeSpec: org.json.JSONObject? = null
    private var scopeCardView: android.widget.LinearLayout? = null
    private var scopeEb: android.widget.TextView? = null
    private var scopeTitle: android.widget.TextView? = null
    private var scopeSub: android.widget.TextView? = null
    private var scopeHint: android.widget.TextView? = null
    private var scopeBar: android.widget.ProgressBar? = null

    private fun scopeEnsureCard(): android.widget.LinearLayout {
        scopeCardView?.let { return it }
        val d = density
        val card = android.widget.LinearLayout(this)
        card.orientation = android.widget.LinearLayout.VERTICAL
        card.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xE60F151C.toInt())
            cornerRadius = 12 * d
            setStroke((2 * d).toInt(), 0xFF2A323C.toInt())
        }
        card.setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (16 * d).toInt())
        card.isFocusable = false
        fun text(color: Int, sp: Float, bold: Boolean, top: Int): android.widget.TextView {
            val t = android.widget.TextView(this)
            t.setTextColor(color)
            t.textSize = sp
            if (bold) t.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
            card.addView(t, android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (top * d).toInt() })
            return t
        }
        scopeEb = text(0xFFF4C242.toInt(), 12f, true, 0).also { it.letterSpacing = 0.08f; it.isAllCaps = true }
        scopeTitle = text(Color.WHITE, 20f, true, 6)
        scopeSub = text(0xFFC9D2DC.toInt(), 14f, false, 4)
        scopeHint = text(0xFF9AA6B4.toInt(), 13f, false, 8)
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 1000
        bar.progressDrawable.setColorFilter(Color.parseColor(BAR_ACCENT), android.graphics.PorterDuff.Mode.SRC_IN)
        card.addView(bar, android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (4 * d).toInt()).apply { topMargin = (10 * d).toInt() })
        scopeBar = bar
        card.visibility = View.GONE
        root.addView(card, FrameLayout.LayoutParams((440 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        scopeCardView = card
        return card
    }

    private fun showScopeCard(json: String) {
        val j = try { if (json.isEmpty()) null else org.json.JSONObject(json) } catch (_: Exception) { null }
        scopeSpec = j
        if (j == null) { scopeCardView?.visibility = View.GONE; return }
        val card = scopeEnsureCard()
        fun set(t: android.widget.TextView?, s: String) { t ?: return; t.text = s; t.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE }
        set(scopeEb, j.optString("eb"))
        set(scopeTitle, j.optString("title"))
        set(scopeSub, j.optString("sub"))
        val bar = j.optInt("bar", -1)
        scopeBar?.visibility = if (bar >= 0) View.VISIBLE else View.GONE
        if (bar >= 0) scopeBar?.progress = bar.coerceIn(0, 1000)
        val lp = card.layoutParams as FrameLayout.LayoutParams
        val right = j.optString("pos") == "right"
        lp.gravity = Gravity.BOTTOM or (if (right) Gravity.END else Gravity.START)
        lp.leftMargin = (40 * density).toInt(); lp.rightMargin = (40 * density).toInt(); lp.bottomMargin = (48 * density).toInt()
        card.layoutParams = lp
        updateScopeCard()
    }

    // Shown over the full screen picture (and over the page too when the page asks), never with the button bar up.
    private fun updateScopeCard() {
        val card = scopeCardView ?: return
        val j = scopeSpec
        val show = j != null && !fsControlsMode && (fullScreenActive() || j.optBoolean("page"))
        if (show && j != null) {
            val h = if (!fullScreenActive() && j.has("hintPage")) j.optString("hintPage") else j.optString("hint")
            scopeHint?.text = h
            scopeHint?.visibility = if (h.isEmpty()) View.GONE else View.VISIBLE
        }
        card.visibility = if (show) View.VISIBLE else View.GONE
        if (show) root.bringChildToFront(card)
    }

    private fun scopeKeyActive(kind: String): Boolean =
        scopeSpec?.optBoolean(kind) == true && scopeCardView?.visibility == View.VISIBLE

    private fun scopeKey(kind: String) {
        webView.evaluateJavascript("window.__tvScopeKey && window.__tvScopeKey('" + kind + "')", null)
    }

    // Label of one control-bar button, from the player's latest status (null = not known yet).
    private fun barLabel(id: String, j: org.json.JSONObject?): String = when (id) {
        "play" -> if (j?.optBoolean("paused") == true) tr("Play", "再生") else tr("Pause", "一時停止")
        "back" -> "-" + skipText(SKIP_SIZES[skipIdx])
        "fwd" -> "+" + skipText(SKIP_SIZES[skipIdx])
        "mute" -> if (j != null && j.optDouble("vol", 1.0) <= 0.0) tr("Unmute", "ミュート解除") else tr("Mute", "ミュート")
        "cc" -> if (j?.optBoolean("ppv") == true) (tr("Language", "言語") + ": " + (if (j?.optString("lang") == "en") "English" else "日本語")) else ccLabel()
        "quality" -> {
            val q = j?.optString("q", "") ?: ""
            if (q.isNotEmpty()) barQuality = if (q.equals("auto", true)) tr("Auto", "自動") else q
            if (barQuality.isEmpty()) tr("Auto", "自動") else barQuality
        }
        "speed" -> (j?.optDouble("rate", 1.0) ?: 1.0).toString() + "x"
        "full" -> if (fullScreenActive()) tr("Exit full screen", "全画面を終了") else tr("Full screen", "全画面")
        "index" -> ""   // drawn as a telescope
        "prev" -> tr("Previous video", "前の動画")
        "next" -> tr("Next video", "次の動画")
        "bell" -> tr("Entrances", "入場") + ": " + bellNames()[bellModeNow()]
        else -> id
    }

    // What one control-bar button shows as an icon (k), with its number or badge (t), filled (on) or greyed out (off).
    // The in-page bars draw it with assets/baricons.js, the full screen bar with BarIconDrawable: the same shapes.
    private class BarIcon(val k: String, val t: String = "", val on: Boolean = false, val off: Boolean = false)

    private fun barIcon(id: String, j: org.json.JSONObject?): BarIcon {
        val skip = SKIP_SIZES[skipIdx]
        val skipShort = if (skip < 60) skip.toString() else (skip / 60).toString() + "m"
        return when (id) {
            "play" -> BarIcon(if (j?.optBoolean("paused") == true) "play" else "pause")
            "back" -> BarIcon("back", skipShort)
            "fwd" -> BarIcon("fwd", skipShort)
            "mute" -> BarIcon(if (j != null && j.optDouble("vol", 1.0) <= 0.0) "muted" else "mute")
            "cc" -> if (j?.optBoolean("ppv") == true) BarIcon("cc", if (j.optString("lang") == "en") "EN" else "JA") else BarIcon("cc", when (ccMode) { 1 -> "EN"; 2 -> "JA"; else -> "CC" }, ccMode != 0)   // the box names the language when on
            "quality" -> {
                val q = barLabel("quality", j)
                BarIcon("gear", if (q == tr("Auto", "自動")) "A" else q.removeSuffix("p"))
            }
            "speed" -> {
                val r = j?.optDouble("rate", 1.0) ?: 1.0
                BarIcon("speed", if (r == Math.floor(r)) r.toInt().toString() + "x" else r.toString())
            }
            "full" -> BarIcon(if (fullScreenActive()) "exit" else "full")
            // Greyed out (never hidden, so nothing moves) when the list under the player has no video that way.
            "prev" -> BarIcon("prev", off = j?.optBoolean("pv") != true)
            "next" -> BarIcon("next", off = j?.optBoolean("nx") != true)
            // Grey when this video has no StarScope bell time; filled when entrances are skipped.
            "bell" -> BarIcon(if (bellModeNow() == 2) "bell2" else "bell", on = bellModeNow() >= 1, off = j?.optBoolean("bl") != true)
            else -> BarIcon(id)
        }
    }

    // The same icons as assets/baricons.js, drawn natively for the full screen bar, in a 28 x 28 box (24 + 2 each side).
    private inner class BarIconDrawable(private val b: BarIcon, private val color: Int, private val px: Int) : android.graphics.drawable.Drawable() {
        override fun draw(c: android.graphics.Canvas) {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.color = color
            p.strokeCap = android.graphics.Paint.Cap.ROUND
            p.strokeJoin = android.graphics.Paint.Join.ROUND
            fun stroke(w: Float) { p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = w }
            fun fill() { p.style = android.graphics.Paint.Style.FILL }
            fun poly(vararg xy: Float, close: Boolean): android.graphics.Path {
                val path = android.graphics.Path(); path.moveTo(xy[0], xy[1])
                var i = 2; while (i < xy.size) { path.lineTo(xy[i], xy[i + 1]); i += 2 }
                if (close) path.close(); return path
            }
            fun arc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) = c.drawArc(cx - r, cy - r, cx + r, cy + r, start, sweep, false, p)
            fun label(x: Float, y: Float, size: Float, t: String, align: android.graphics.Paint.Align, col: Int = color) {
                val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                tp.color = col; tp.textSize = size; tp.textAlign = align
                tp.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
                c.drawText(t, x, y, tp)
            }
            c.save()
            c.scale(px / 28f, px / 28f)
            c.translate(2f, 2f)
            when (b.k) {
                "prev" -> { stroke(2.4f); c.drawLine(6f, 5f, 6f, 19f, p); fill(); c.drawPath(poly(18.5f, 5.5f, 9f, 12f, 18.5f, 18.5f, close = true), p) }
                "next" -> { stroke(2.4f); c.drawLine(18f, 5f, 18f, 19f, p); fill(); c.drawPath(poly(5.5f, 5.5f, 15f, 12f, 5.5f, 18.5f, close = true), p) }
                "play" -> { fill(); c.drawPath(poly(7f, 4.5f, 19.5f, 12f, 7f, 19.5f, close = true), p) }
                "pause" -> { fill(); c.drawRoundRect(6f, 5f, 10f, 19f, 1f, 1f, p); c.drawRoundRect(14f, 5f, 18f, 19f, 1f, 1f, p) }
                "back", "fwd" -> {
                    stroke(2f)
                    if (b.k == "back") { arc(12f, 12f, 7.5f, 180f, -315f); c.drawPath(poly(4f, 3.5f, 4f, 8f, 8.5f, 8f, close = false), p) }
                    else { arc(12f, 12f, 7.5f, 0f, 315f); c.drawPath(poly(20f, 3.5f, 20f, 8f, 15.5f, 8f, close = false), p) }
                    label(12f, 15.3f, if (b.t.length > 2) 6.3f else 7.5f, b.t, android.graphics.Paint.Align.CENTER)
                }
                "mute", "muted" -> {
                    fill(); c.drawPath(poly(4f, 9.5f, 7.5f, 9.5f, 12f, 5.5f, 12f, 18.5f, 7.5f, 14.5f, 4f, 14.5f, close = true), p)
                    stroke(2f)
                    if (b.k == "mute") { arc(12.85f, 12f, 4f, -48.6f, 97.2f); arc(12.9f, 12f, 7.5f, -47.2f, 94.4f) }
                    else { c.drawLine(16f, 9.5f, 21f, 14.5f, p); c.drawLine(21f, 9.5f, 16f, 14.5f, p) }
                }
                "cc" -> {
                    if (b.on) fill() else stroke(2f)
                    c.drawRoundRect(3f, 5.5f, 21f, 18.5f, 2.5f, 2.5f, p)
                    if (b.on) { stroke(2f); c.drawRoundRect(3f, 5.5f, 21f, 18.5f, 2.5f, 2.5f, p) }
                    label(12f, 14.8f, 6.8f, b.t, android.graphics.Paint.Align.CENTER, if (b.on) 0xFF0B1118.toInt() else color)
                }
                "gear" -> {
                    stroke(1.9f); c.drawCircle(12f, 12f, 3f, p); c.drawCircle(12f, 12f, 6.5f, p)
                    stroke(2.6f); p.strokeCap = android.graphics.Paint.Cap.BUTT
                    for (i in 0 until 8) {
                        val a = i * Math.PI / 4; val cs = Math.cos(a).toFloat(); val sn = Math.sin(a).toFloat()
                        c.drawLine(12f + 6.5f * cs, 12f + 6.5f * sn, 12f + 9f * cs, 12f + 9f * sn, p)
                    }
                    p.strokeCap = android.graphics.Paint.Cap.ROUND
                }
                "speed" -> { stroke(2f); arc(12f, 17f, 8f, 180f, 180f); stroke(2.2f); c.drawLine(12f, 17f, 16f, 12f, p); fill(); c.drawCircle(12f, 17f, 1.7f, p) }
                "full" -> { stroke(2.3f); for (q in listOf(floatArrayOf(4f, 9f, 4f, 4f, 9f, 4f), floatArrayOf(20f, 9f, 20f, 4f, 15f, 4f), floatArrayOf(4f, 15f, 4f, 20f, 9f, 20f), floatArrayOf(20f, 15f, 20f, 20f, 15f, 20f))) c.drawPath(poly(*q, close = false), p) }
                "bell", "bell2" -> {
                    val path = android.graphics.Path()
                    path.moveTo(6f, 16.5f); path.lineTo(6f, 11f)
                    path.arcTo(android.graphics.RectF(6f, 5f, 18f, 17f), 180f, 180f)
                    path.lineTo(18f, 16.5f); path.lineTo(20f, 18.5f); path.lineTo(4f, 18.5f); path.close()
                    if (b.on || b.k == "bell2") fill() else stroke(2f)
                    c.drawPath(path, p)
                    stroke(2.2f); c.drawLine(10f, 21f, 14f, 21f, p)
                    if (b.k == "bell2") c.drawPath(poly(20.5f, 3.5f, 24f, 6.5f, 20.5f, 9.5f, close = false), p)
                }
                "exit" -> { stroke(2.3f); for (q in listOf(floatArrayOf(9f, 4f, 9f, 9f, 4f, 9f), floatArrayOf(15f, 4f, 15f, 9f, 20f, 9f), floatArrayOf(9f, 20f, 9f, 15f, 4f, 15f), floatArrayOf(15f, 20f, 15f, 15f, 20f, 15f))) c.drawPath(poly(*q, close = false), p) }
            }
            if ((b.k == "gear" || b.k == "speed") && b.t.isNotEmpty()) label(26f, 5f, 7.5f, b.t, android.graphics.Paint.Align.RIGHT)
            c.restore()
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        override fun getIntrinsicWidth(): Int = px
        override fun getIntrinsicHeight(): Int = px
    }

    // What a control-bar button does; used by the full screen overlay and the in-page bar alike.
    private fun barAction(id: String) {
        when (id) {
            "play" -> playerCommand("toggle", 0)
            "back" -> playerCommand("seek", -SKIP_SIZES[skipIdx])
            "fwd" -> playerCommand("seek", SKIP_SIZES[skipIdx])
            "mute" -> playerCommand("mute", 0)
            // Pay-per-view video pages have no captions to cycle: this button switches the commentary language.
            "cc" -> if (isPpvHost(webView.url)) webView.evaluateJavascript("window.__tvCommentary && window.__tvCommentary('toggle')", null) else cycleCc()
            "quality" -> playerCommand("quality", 0)
            "speed" -> playerCommand("speed", 0)
            // The video before or after this one in the list under the player (nothing happens when greyed out).
            "prev" -> webView.evaluateJavascript("window.__tvGoNeighbor && window.__tvGoNeighbor(-1)", null)
            "next" -> webView.evaluateJavascript("window.__tvGoNeighbor && window.__tvGoNeighbor(1)", null)
            // OK on the bell: straight to 8 s before the bell (nothing happens when greyed out).
            "bell" -> webView.evaluateJavascript("window.__tvScopeBell && window.__tvScopeBell()", null)
            "index" -> {
                val open = { webView.evaluateJavascript("window.__tvIndexOpen && window.__tvIndexOpen()", null); Unit }
                if (fullScreenActive()) {
                    // The panel is part of the page, so full screen closes first; the video keeps playing behind it.
                    hideFsOverlay()
                    hideCustomView()
                    handler.postDelayed({ open() }, 600)
                } else open()
            }
            "full" -> if (fullScreenActive()) {
                hideFsOverlay()
                hideCustomView()
            } else {
                webAppInterface.triggerFullScreen()
            }
        }
    }

    private fun fmtTime(sec: Double): String {
        val t = sec.toInt().coerceAtLeast(0)
        val h = t / 3600
        val m = (t % 3600) / 60
        val sc = t % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sc) else String.format("%d:%02d", m, sc)
    }

    private fun pollFsStatus() {
        webView.evaluateJavascript(
            "(window.__tvRefreshStatus && window.__tvRefreshStatus(), window.__tvStatusJson || '')"
        ) { raw ->
            if (!fsControlsMode || raw == null || raw == "null") return@evaluateJavascript
            try {
                val str = org.json.JSONTokener(raw).nextValue() as? String ?: return@evaluateJavascript
                if (str.isEmpty()) return@evaluateJavascript
                val j = org.json.JSONObject(str)
                val t = j.optDouble("t", 0.0)
                val d = j.optDouble("d", 0.0)
                // The player may have its own captions on from the start: show that as the current state.
                if (ccMode == 0 && j.optString("cc", "Off") != "Off") ccMode = 3
                for ((id, btn) in fsBtns) if (id != "index") fsSetIcon(btn, id, j)
                fsTimeText?.text = fmtTime(t) + " / " + fmtTime(d)
                fsProgress?.progress = if (d > 0) (t / d * 1000).toInt() else 0
            } catch (_: Exception) {
            }
        }
    }

    // ---------------------------------------------------------------- captions (EN / JA / off)

    private fun ccLabel(): String = when (ccMode) {
        1 -> "CC: EN"
        2 -> "CC: 日本語"
        3 -> tr("CC: Original", "字幕: 原文")
        else -> tr("CC: Off", "字幕: オフ")
    }

    private fun cycleCc() {
        // Public builds (2.68.8): no translated captions. The button only switches the player's own captions on and off.
        if (!BuildConfig.ENABLE_CC_TRANSLATE) {
            if (ccMode == 0) {
                ccCheckPlayerTracks()
            } else {
                ccMode = 0
                fsSetIcon(fsBtnCc, "cc", null)
                playerCommand("ccoff", 0)
                handler.removeCallbacks(ccTick)
                ccTicking = false
                ccView?.visibility = View.GONE
            }
            return
        }
        ccMode = when (ccMode) { 0 -> 1; 1 -> 2; 2 -> 0; else -> 1 }
        fsSetIcon(fsBtnCc, "cc", null)
        // The player's own captions always go off: ours replace them (and are shown or hidden below).
        playerCommand("ccoff", 0)
        if (ccMode == 0) {
            handler.removeCallbacks(ccTick)
            ccTicking = false
            ccView?.visibility = View.GONE
        } else {
            ccStart()
        }
    }

    private val ccHideNote = Runnable { if (ccMode == 0) ccView?.visibility = View.GONE }

    // Asks the player whether it has caption tracks of its own: yes -> show them, no -> say there are none.
    private fun ccCheckPlayerTracks() {
        webView.evaluateJavascript("window.__tvCcJson = ''; window.__tvCcRefresh && window.__tvCcRefresh(); 1", null)
        handler.postDelayed({
            webView.evaluateJavascript("window.__tvCcJson || ''") { raw ->
                val str = try { org.json.JSONTokener(raw ?: "").nextValue() as? String ?: "" } catch (_: Exception) { "" }
                val n = try { org.json.JSONObject(str).optJSONArray("tracks")?.length() ?: 0 } catch (_: Exception) { 0 }
                if (n > 0) {
                    ccMode = 3
                    fsSetIcon(fsBtnCc, "cc", null)
                    playerCommand("ccnative", 0)
                } else {
                    ccMode = 0
                    fsSetIcon(fsBtnCc, "cc", null)
                    playerCommand("ccoff", 0)
                    handler.removeCallbacks(ccTick)
                    ccTicking = false
                    ccSentences = null
                    ccShowMessage(tr("Closed captions not available for this video", "この動画には字幕がありません"))
                    handler.removeCallbacks(ccHideNote)
                    handler.postDelayed(ccHideNote, 6000)
                }
            }
        }, 1200)
    }

    private fun ccEnsureView(): android.widget.TextView {
        ccView?.let { return it }
        val v = android.widget.TextView(this)
        v.setTextColor(Color.WHITE)
        v.textSize = 24f
        v.gravity = Gravity.CENTER
        v.setShadowLayer(4f, 0f, 2f, Color.BLACK)
        v.setBackgroundColor(0x99000000.toInt())
        val padH = (16 * density).toInt()
        val padV = (6 * density).toInt()
        v.setPadding(padH, padV, padH, padV)
        v.maxWidth = (resources.displayMetrics.widthPixels * 0.8f).toInt()
        v.isFocusable = false
        v.visibility = View.GONE
        root.addView(
            v,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = (48 * density).toInt() }
        )
        ccView = v
        return v
    }

    private fun ccShowMessage(msg: String) {
        val v = ccEnsureView()
        v.text = msg
        v.alpha = 0.8f
        v.visibility = View.VISIBLE
        root.bringChildToFront(v)
    }

    private fun ccStart() {
        if (!BuildConfig.ENABLE_CC_TRANSLATE) return   // translated captions are for private builds only
        ccEnsureView()
        if (!ccTicking) {
            ccTicking = true
            handler.removeCallbacks(ccTick)
            handler.post(ccTick)
        }
        if (ccSentences == null && !ccLoading) {
            ccLoading = true
            ccFailed = false
            ccShowMessage(tr("Loading captions...", "字幕を読み込み中..."))
            webView.evaluateJavascript("window.__tvVideoId = ''; window.__tvCcRefresh && window.__tvCcRefresh(); 1", null)
            handler.postDelayed({
                webView.evaluateJavascript(
                    "(window.__tvVideoId || '') + '|' + ((document.querySelector('iframe[src*=vimeo], iframe[src*=player]') || {}).src || '')"
                ) { raw ->
                    val str = try { org.json.JSONTokener(raw ?: "").nextValue() as? String ?: "" } catch (_: Exception) { "" }
                    val cut = str.indexOf('|')
                    val vid = if (cut >= 0) str.substring(0, cut) else ""
                    val src = if (cut >= 0) str.substring(cut + 1) else ""
                    if (src != ccKey) {
                        ccKey = src
                        ccCache.clear()
                    }
                    val ua = webView.settings.userAgentString
                    Thread {
                        val vtt = fetchCcVtt(src, vid, ua)
                        val list = if (vtt != null) parseVttToSentences(vtt) else null
                        runOnUiThread {
                            ccLoading = false
                            if (list != null && list.isNotEmpty()) {
                                ccSentences = list
                                ccFailed = false
                                ccStartWorker(ua)
                            } else {
                                ccFailed = true
                                // No caption file: use the player's own captions if it has any, otherwise say there are none.
                                ccView?.visibility = View.GONE
                                ccCheckPlayerTracks()
                                if (fsControlsMode) showCcDebug()
                            }
                        }
                    }.start()
                }
            }, 900)
        } else if (ccSentences != null) {
            val ua = webView.settings.userAgentString
            ccStartWorker(ua)
        }
    }

    private val ccTick: Runnable = object : Runnable {
        override fun run() {
            if ((ccMode != 1 && ccMode != 2) || !fullScreenActive()) {
                ccTicking = false
                ccView?.visibility = View.GONE
                return
            }
            webView.evaluateJavascript(
                "(window.__tvRefreshStatus && window.__tvRefreshStatus(), window.__tvStatusJson || '')"
            ) { raw ->
                try {
                    val str = org.json.JSONTokener(raw ?: "").nextValue() as? String ?: ""
                    if (str.isNotEmpty()) ccNow = org.json.JSONObject(str).optDouble("t", ccNow)
                } catch (_: Exception) {
                }
                ccRender()
            }
            handler.postDelayed(this, 350)
        }
    }

    private fun ccTargetJa(): Boolean = ccMode == 2

    private fun ccRender() {
        val v = ccView ?: return
        if (ccMode != 1 && ccMode != 2) return
        val list = ccSentences ?: return
        if (list.isEmpty()) return
        val t = ccNow
        var lo = 0
        var hi = list.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (list[mid].start <= t) { idx = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (idx < 0 || t > list[idx].end + 1.0) {
            v.visibility = View.GONE
            return
        }
        val sentence = list[idx]
        val tl = if (ccTargetJa()) "ja" else "en"
        val needs = sentence.ja != ccTargetJa()
        val translated = if (needs) ccCache[tl + ":" + idx] else null
        v.text = translated ?: sentence.text
        v.alpha = if (needs && translated == null) 0.55f else 1f
        v.translationY = if (fsControlsMode) -((fsOverlay?.height ?: 0).toFloat()) else 0f
        v.visibility = View.VISIBLE
        if (root.getChildAt(root.childCount - 1) !== v) root.bringChildToFront(v)
    }

    // Translates the sentences just ahead of the playhead, one at a time, and keeps them for later.
    private fun ccStartWorker(ua: String) {
        if (ccWorkerRunning) return
        ccWorkerRunning = true
        Thread {
            try {
                while ((ccMode == 1 || ccMode == 2) && ccSentences != null) {
                    val list = ccSentences ?: break
                    val toJa = ccTargetJa()
                    val tl = if (toJa) "ja" else "en"
                    val t = ccNow
                    var target = -1
                    var i = 0
                    var lo = 0
                    var hi = list.size - 1
                    while (lo <= hi) {
                        val mid = (lo + hi) / 2
                        if (list[mid].start < t - 3) lo = mid + 1 else hi = mid - 1
                    }
                    i = lo
                    while (i < list.size && list[i].start < t + 240) {
                        if (list[i].ja != toJa && !ccCache.containsKey(tl + ":" + i)) { target = i; break }
                        i++
                    }
                    if (target < 0) {
                        Thread.sleep(700)
                        continue
                    }
                    val out = ccTranslate(list[target].text, tl, ua)
                    if (out != null) ccCache[tl + ":" + target] = out else Thread.sleep(2500)
                    Thread.sleep(150)
                }
            } finally {
                ccWorkerRunning = false
            }
        }.start()
    }

    // Google's free web translation, one sentence per request, backing off if it asks us to slow down.
    private fun ccTranslate(text: String, tl: String, ua: String): String? {
        // Private builds only (2.68.8): public builds never call the translator, for captions or for titles.
        if (!BuildConfig.ENABLE_CC_TRANSLATE) return null
        if (System.currentTimeMillis() < ccBackoffUntil) return null
        return try {
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=" + tl +
                "&dt=t&q=" + java.net.URLEncoder.encode(text, "UTF-8")
            val (code, body) = httpGetText(url, 200000, ua)
            if (code == 429 || code == 403 || code == 503) {
                ccBackoffUntil = System.currentTimeMillis() + 60000
                null
            } else if (code != 200) {
                null
            } else {
                val segs = org.json.JSONArray(body).getJSONArray(0)
                val sb = StringBuilder()
                for (k in 0 until segs.length()) {
                    val seg = segs.optJSONArray(k) ?: continue
                    sb.append(seg.optString(0, ""))
                }
                sb.toString().trim().ifEmpty { null }
            }
        } catch (_: Exception) {
            null
        }
    }

    // Finds the video's caption file (WebVTT) through the player's settings and returns its text.
    private fun fetchCcVtt(src: String, vid: String, ua: String): String? {
        val configs = ArrayList<String>()
        val h = Regex("[?&]h=([0-9a-fA-F]+)").find(src)?.groupValues?.get(1)
        val hq = if (h != null) "?h=" + h else ""
        if (vid.isNotEmpty()) configs.add("https://player.vimeo.com/video/" + vid + "/config" + hq)
        val m = Regex("video/(\\d+)").find(src)
        if (m != null) configs.add("https://player.vimeo.com/video/" + m.groupValues[1] + "/config" + hq)
        if (src.contains("/event/")) {
            try {
                val (_, html) = httpGetText(src, 800000, ua)
                val cm = Regex("\"config_url\"\\s*:\\s*\"([^\"]+)\"").find(html)
                if (cm != null) configs.add(cm.groupValues[1].replace("\\/", "/").replace("\\u0026", "&"))
                val vm = Regex("player\\.vimeo\\.com\\\\?/video\\\\?/(\\d+)").find(html)
                if (vm != null) configs.add("https://player.vimeo.com/video/" + vm.groupValues[1] + "/config")
            } catch (_: Exception) {
            }
        }
        for (cfg in configs) {
            try {
                val (code, body) = httpGetText(cfg, 800000, ua)
                if (code != 200) continue
                val tt = org.json.JSONObject(body).optJSONObject("request")?.optJSONArray("text_tracks") ?: continue
                for (i in 0 until tt.length()) {
                    var u = tt.getJSONObject(i).optString("url", "")
                    if (u.startsWith("/")) u = "https://player.vimeo.com" + u
                    if (u.isEmpty()) continue
                    val (c2, vtt) = httpGetText(u, 6000000, ua)
                    if (c2 == 200 && vtt.contains("-->")) return vtt
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun isJapaneseText(t: String): Boolean {
        var ja = 0
        for (c in t) {
            if ((c in '\u3040'..'\u30ff') || (c in '\u4e00'..'\u9fff')) ja++
        }
        return ja > 0 && ja * 5 >= t.length
    }

    private fun isCjkChar(c: Char): Boolean =
        (c in '\u3000'..'\u30ff') || (c in '\u4e00'..'\u9fff') || (c in '\uff00'..'\uffef')

    // Turns the caption file's short, mid-sentence cues into whole sentences with the stray spaces removed.
    private fun parseVttToSentences(vtt: String): List<CcSentence> {
        val timeRe = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[.,](\\d{3})")
        val tagRe = Regex("<[^>]+>")
        val spaceRe = Regex("\\s+")
        val cjkGap = Regex("(?<=[\\u3000-\\u30ff\\u4e00-\\u9fff\\uff00-\\uffef])\\s+(?=[\\u3000-\\u30ff\\u4e00-\\u9fff\\uff00-\\uffef])")
        fun sec(h: String, mn: String, s: String, ms: String): Double =
            (if (h.isEmpty()) 0 else h.toInt()) * 3600.0 + mn.toInt() * 60 + s.toInt() + ms.toInt() / 1000.0

        val out = ArrayList<CcSentence>()
        val lines = vtt.split("\n")
        val cur = StringBuilder()
        var curStart = 0.0
        var curEnd = 0.0
        var lastText = ""
        fun flush() {
            val tx = cur.toString().trim()
            if (tx.isNotEmpty()) out.add(CcSentence(curStart, curEnd, tx, isJapaneseText(tx)))
            cur.setLength(0)
        }
        var i = 0
        while (i < lines.size) {
            val m = timeRe.find(lines[i])
            if (m == null) { i++; continue }
            val g = m.groupValues
            val st = sec(g[1], g[2], g[3], g[4])
            val en = sec(g[5], g[6], g[7], g[8])
            val sb = StringBuilder()
            i++
            while (i < lines.size && lines[i].trim().isNotEmpty()) {
                sb.append(lines[i].trim()).append(' ')
                i++
            }
            var tx = sb.toString().replace(tagRe, "").replace(spaceRe, " ").trim()
            tx = tx.replace(cjkGap, "")
            if (tx.none { it.isLetterOrDigit() }) continue
            if (tx == lastText) continue
            lastText = tx
            if (cur.isNotEmpty() && (st - curEnd > 2.0 || cur.length > 160)) flush()
            if (cur.isEmpty()) {
                curStart = st
                cur.append(tx)
            } else {
                val a = cur[cur.length - 1]
                val b = tx[0]
                if (!(isCjkChar(a) || isCjkChar(b))) cur.append(' ')
                cur.append(tx)
            }
            curEnd = maxOf(curEnd, en)
            val last = tx[tx.length - 1]
            if (last == '.' || last == '!' || last == '?' || last == '。' || last == '！' || last == '？') flush()
        }
        flush()
        return out
    }

    // ---- Caption debugging (shown after the CC button is pressed) ----
    private fun showCcDebug() {
        val dbg = fsDebugView ?: return
        dbg.text = "CC debug: reading..."
        dbg.visibility = View.VISIBLE
        webView.evaluateJavascript("window.__tvCueCount = window.__tvCueCount || 0; window.__tvCcJson = ''; window.__tvCcRefresh && window.__tvCcRefresh(); 1", null)
        handler.postDelayed({ readCcDebug() }, 800)
        handler.postDelayed({ if (dbg.visibility == View.VISIBLE) readCcDebug() }, 4000)
        handler.postDelayed({ dbg.visibility = View.GONE }, 30000)
    }

    private fun readCcDebug() {
        val dbg = fsDebugView ?: return
        webView.evaluateJavascript("window.__tvCcJson || ''") { raw ->
            if (raw == null || raw == "null") return@evaluateJavascript
            val str = try { org.json.JSONTokener(raw).nextValue() as? String ?: "" } catch (_: Exception) { "" }
            if (str.isEmpty()) return@evaluateJavascript
            val j = try { org.json.JSONObject(str) } catch (_: Exception) { return@evaluateJavascript }
            val sb = StringBuilder("CC debug\n")
            if (j.has("err")) sb.append("Player: ").append(j.optString("err")).append('\n')
            val tracks = j.optJSONArray("tracks")
            sb.append("Player tracks: ").append(tracks?.length() ?: 0).append('\n')
            if (tracks != null) {
                for (i in 0 until tracks.length()) {
                    val t = tracks.getJSONObject(i)
                    sb.append("  ").append(t.optString("language")).append(" | ").append(t.optString("label"))
                        .append(" | ").append(t.optString("kind")).append(" | ").append(t.optString("mode")).append('\n')
                }
            }
            sb.append("Lines seen while showing: ").append(j.optInt("cues", 0))
            val last = j.optString("last", "")
            if (last.isNotEmpty()) sb.append("  last: ").append(last.take(60))
            sb.append('\n')
            dbg.text = sb.toString() + "Caption file: checking..."
            val src = j.optString("src", "")
            if (src.isEmpty()) {
                dbg.text = sb.toString() + "Caption file: no player address"
                return@evaluateJavascript
            }
            val ua = webView.settings.userAgentString
            Thread {
                val report = ccFileReport(src, ua)
                runOnUiThread { if (dbg.visibility == View.VISIBLE) dbg.text = sb.toString() + report }
            }.start()
        }
    }

    // Looks up the player's own caption files (with the site as referrer) and reports whether they can be read.
    private fun ccFileReport(src: String, ua: String): String {
        val out = StringBuilder()
        try {
            var cfg: String? = null
            val m = Regex("video/(\\d+)").find(src)
            if (m != null) {
                val h = Regex("[?&]h=([0-9a-fA-F]+)").find(src)?.groupValues?.get(1)
                cfg = "https://player.vimeo.com/video/" + m.groupValues[1] + "/config" + (if (h != null) "?h=" + h else "")
            } else {
                // Live-event style embed (vimeo.com/event/...): look inside the embed page for the video's config link.
                val (ec, html) = httpGetText(src, 800000, ua)
                out.append("Embed page: HTTP ").append(ec).append(", ").append(html.length / 1024).append(" KB\n")
                val cm = Regex("\"config_url\"\\s*:\\s*\"([^\"]+)\"").find(html)
                if (cm != null) {
                    cfg = cm.groupValues[1].replace("\\/", "/").replace("\\u0026", "&")
                } else {
                    val vm = Regex("player\\.vimeo\\.com\\\\?/video\\\\?/(\\d+)").find(html)
                    if (vm != null) cfg = "https://player.vimeo.com/video/" + vm.groupValues[1] + "/config"
                }
                out.append("Has text_tracks: ").append(html.contains("text_tracks")).append(", .vtt links: ")
                    .append(Regex("\\.vtt").findAll(html).count()).append(", config link: ")
                    .append(if (cfg != null) "found" else "not found").append('\n')
            }
            if (cfg == null) return out.toString()
            val (code, body) = httpGetText(cfg, 400000, ua)
            out.append("Config: HTTP ").append(code).append('\n')
            if (code != 200) return out.toString()
            val tt = org.json.JSONObject(body).optJSONObject("request")?.optJSONArray("text_tracks")
            out.append("Config caption tracks: ").append(tt?.length() ?: 0).append('\n')
            if (tt != null) {
                for (i in 0 until tt.length().coerceAtMost(4)) {
                    val t = tt.getJSONObject(i)
                    var u = t.optString("url", "")
                    if (u.startsWith("/")) u = "https://player.vimeo.com" + u
                    out.append("  ").append(t.optString("lang")).append(" | ").append(t.optString("label"))
                        .append(" | ").append(t.optString("kind")).append(" -> ")
                    if (u.isEmpty()) {
                        out.append("no file link\n")
                    } else {
                        val (c2, txt) = httpGetText(u, 2000000, ua)
                        val cues = Regex("-->").findAll(txt).count()
                        out.append("file HTTP ").append(c2).append(", ").append(cues).append(" lines, ")
                            .append(txt.length / 1024).append(" KB\n")
                    }
                }
            }
        } catch (e: Exception) {
            out.append("Caption file error: ").append(e.javaClass.simpleName).append(' ').append((e.message ?: "").take(80))
        }
        return out.toString()
    }

    private fun httpGetText(url: String, maxChars: Int, ua: String): Pair<Int, String> {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Referer", "https://www.stardom-world.com/")
        c.setRequestProperty("User-Agent", ua)
        val code = c.responseCode
        val text = try {
            (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { r ->
                val buf = CharArray(8192)
                val sb = StringBuilder()
                while (sb.length < maxChars) {
                    val n = r.read(buf)
                    if (n < 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            } ?: ""
        } catch (_: Exception) { "" }
        c.disconnect()
        return Pair(code, text)
    }

    // Takes keyboard focus off the player frame (a focused player keeps its controls on screen).
    private fun releasePlayerFocus() {
        webView.evaluateJavascript(
            "window.__tvHidePlayerControls && window.__tvHidePlayerControls()", null
        )
    }

    private var fsLastInteraction = 0L
    private var fsPulseRunning = false
    private var fsPulseFlip = false

    private val fsPulse: Runnable = object : Runnable {
        override fun run() {
            val cv = fullScreenView() ?: run { fsPulseRunning = false; return }
            if (SystemClock.uptimeMillis() - fsLastInteraction < CONTROLS_IDLE_MS) {
                // While the player's buttons are being walked, the pointer pulses stop: they made
                // the controls flicker and knocked the keyboard focus back to the first button.
                if (!fsControlsMode) {
                    fsPulseFlip = !fsPulseFlip
                    sendFullScreenHover(
                        MotionEvent.ACTION_HOVER_MOVE,
                        cv.width / 2f + if (fsPulseFlip) 3f else -3f,
                        cv.height * 0.4f
                    )
                }
                handler.postDelayed(this, 600)
            } else {
                hidePlayerControls()
            }
        }
    }

    // Shows the player's controls and keeps them up until 8 seconds after the last remote press.
    private fun fullScreenInteraction() {
        fsLastInteraction = SystemClock.uptimeMillis()
        if (!fsPulseRunning && fullScreenActive()) {
            fsPulseRunning = true
            handler.post(fsPulse)
        }
    }

    private fun sendFullScreenHover(action: Int, x: Float, y: Float) {
        val cv = fullScreenView() ?: return
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
        })
        val ev = MotionEvent.obtain(
            now, now, action, 1,
            props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_MOUSE, 0
        )
        cv.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    private fun playerCommand(cmd: String, value: Int) {
        webView.evaluateJavascript(
            "window.__tvPlayerCmd && window.__tvPlayerCmd('" + cmd + "'," + value + ")", null
        )
    }

    // ---------------------------------------------------------------- cursor

    private fun updateCursor() {
        val size = cursorView.layoutParams.width.toFloat()
        cursorView.translationX = cursorX - HOT_X * size
        cursorView.translationY = cursorY - HOT_Y * size
        hoverAtCursor()
    }

    private fun hoverAtCursor() {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = cursorX
            y = cursorY
        })
        val ev = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_HOVER_MOVE, 1,
            props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_CLASS_POINTER, 0
        )
        webView.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    private fun refreshCursorVisibility() {
        cursorView.visibility =
            if (cursorMode && splashDone && customView == null && !onboardingShowing) View.VISIBLE else View.INVISIBLE
    }

    private fun setCursorMode(on: Boolean) {
        cursorMode = on
        refreshCursorVisibility()
        webView.evaluateJavascript(if (on) removeFocusJs else focusJs, null)
        Toast.makeText(this, if (on) tr("Cursor on", "カーソル オン") else tr("Cursor off", "カーソル オフ"), Toast.LENGTH_SHORT).show()
    }

    // ---- Fire TV specifics. Fire OS needs a few full-screen tweaks (see the Fire TV notes in CHANGELOG);
    // everything below is guarded so other devices keep the standard behaviour.

    // The header's category list as an app dialog: dark panel, clearly lighter highlight on the focused
    // row, no radio buttons. Choosing a row hands the choice back to the page's own list.
    private fun showSectionPicker(labelsJson: String, pickFn: String, focusSelector: String) {
        val labels = ArrayList<String>()
        try {
            val arr = org.json.JSONArray(labelsJson)
            for (i in 0 until arr.length()) labels.add(arr.getString(i))
        } catch (_: Exception) {
            return
        }
        if (labels.isEmpty()) return
        val dialog = android.app.Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val panel = android.widget.FrameLayout(this)
        val bg = android.graphics.drawable.GradientDrawable()
        bg.setColor(0xFF3A4656.toInt())
        bg.cornerRadius = 14 * density
        panel.background = bg
        panel.clipToOutline = true

        val list = android.widget.ListView(this)
        list.divider = android.graphics.drawable.ColorDrawable(0x33FFFFFF)
        list.dividerHeight = 1
        list.selector = android.graphics.drawable.ColorDrawable(0xFF7C8EA3.toInt())
        list.setDrawSelectorOnTop(false)
        list.isFocusable = true
        list.adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = labels.size
            override fun getItem(position: Int) = labels[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val t = (convertView as? android.widget.TextView) ?: android.widget.TextView(this@MainActivity)
                t.text = labels[position]
                t.setTextColor(Color.WHITE)
                t.textSize = 22f
                t.setPadding((24 * density).toInt(), (16 * density).toInt(), (24 * density).toInt(), (16 * density).toInt())
                t.setBackgroundColor(Color.TRANSPARENT)
                return t
            }
        }
        list.setOnItemClickListener { _, _, position, _ ->
            dialog.dismiss()
            webView.evaluateJavascript("if (window." + pickFn + ") window." + pickFn + "(" + position + ");", null)
        }
        dialog.setOnDismissListener {
            webView.evaluateJavascript(
                "(function(){ var s = document.querySelector(" + org.json.JSONObject.quote(focusSelector) + "); if (s) s.focus(); })();", null
            )
        }
        panel.addView(list, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        dialog.setContentView(panel)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            val dm = resources.displayMetrics
            w.setLayout((dm.widthPixels * 0.62f).toInt(), (dm.heightPixels * 0.86f).toInt().coerceAtMost(
                ((labels.size * 62 + 8) * density).toInt()
            ))
            w.setGravity(Gravity.CENTER)
        }
        dialog.show()
        list.requestFocus()
        list.setSelection(0)
    }

    private fun isFireTv(): Boolean =
        Build.MANUFACTURER.equals("Amazon", ignoreCase = true) ||
            packageManager.hasSystemFeature("amazon.hardware.fire_tv")

    private fun fullScreenActive(): Boolean = customView != null

    private fun fullScreenView(): View? = customView

    // Fire TV: make every layer of the system full-screen video view fill the screen, unscaled.
    private fun fixFireTvCustomView(view: View) {
        if (customView !== view) return
        @Suppress("DEPRECATION")
        val sb = StringBuilder(
            "FS view " + view.width + "x" + view.height + " web " + webView.width + "x" + webView.height +
                " scale " + webView.scale + " d" + density
        )
        fun walk(v: View, depth: Int) {
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationX = 0f
            v.translationY = 0f
            if (depth > 0) {
                val lp = v.layoutParams
                if (lp != null && (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT)) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT
                    v.layoutParams = lp
                }
            }
            sb.append(" | ").append(v.javaClass.simpleName).append(' ').append(v.width).append('x').append(v.height)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
        }
        walk(view, 0)
        view.requestLayout()
    }

    // Some devices (notably Fire TV sticks) leave the video drawn at its small inline size inside the
    // full-screen player: the controls span the screen but the picture stays in the top-left corner,
    // because the player never learns the window changed size. Briefly changing the full-screen view's
    // size by a couple of pixels, and back, makes the browser send the player a resize so it re-lays
    // out at full size. Harmless where the first layout was already right.
    private val fsNudgeRunnable = Runnable { nudgeFullScreenLayout() }

    private fun scheduleFullScreenResizeNudges() {
        if (!isFireTv()) return
        handler.removeCallbacks(fsNudgeRunnable)
        for (delay in longArrayOf(500L, 1300L, 2600L, 4500L)) {
            handler.postDelayed(fsNudgeRunnable, delay)
        }
    }

    private fun nudgeFullScreenLayout() {
        val v = customView ?: return
        v.setPadding(0, 0, 2, 2)
        handler.postDelayed({ customView?.setPadding(0, 0, 0, 0) }, 150L)
    }

    // ---- Temporary on-screen player diagnostics (they stay on screen so they can be photographed) and a
    // watchdog for a video that never starts after entering full screen.
    private val DEBUG_PLAYER = false
    private var dbgView: android.widget.TextView? = null
    private var fsEnteredAt = 0L
    private var fsStallAction = 0

    private val dbgTick: Runnable = object : Runnable {
        override fun run() {
            val v = dbgView
            if (v != null) {
                webView.evaluateJavascript("(function(){return window.__tvDbg ? window.__tvDbg() : '';})()") { raw ->
                    val page = if (raw == null || raw == "null") "" else raw.trim('"')
                    val fsAge = if (customView != null) ((SystemClock.uptimeMillis() - fsEnteredAt) / 1000).toString() + "s" else "-"
                    v.text = "fs=" + (if (customView != null) 1 else 0) + "(" + fsAge + ") pf=" + (if (playerFocused) 1 else 0) +
                        " cur=" + (if (cursorMode) 1 else 0) + " ctl=" + (if (fsControlsMode) 1 else 0) + " " + page
                    v.bringToFront()
                }
            }
            handler.postDelayed(this, 700)
        }
    }

    private fun startPlayerDebug() {
        if (!DEBUG_PLAYER) return
        val tv = android.widget.TextView(this)
        tv.setTextColor(Color.WHITE)
        tv.setBackgroundColor(0xCC000000.toInt())
        tv.typeface = android.graphics.Typeface.MONOSPACE
        tv.textSize = 11f
        tv.setPadding(8, 2, 8, 2)
        tv.isFocusable = false
        tv.isClickable = false
        dbgView = tv
        root.addView(
            tv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
        )
        handler.post(dbgTick)
    }

    // Full screen entered but the picture never starts moving: ask it to play after 10 s, and after
    // 25 s leave full screen and load the player again (once), instead of spinning for ever.
    private val fsStallCheck: Runnable = Runnable {
        if (customView != null) {
            webView.evaluateJavascript("(function(){return window.__tvPlayState ? window.__tvPlayState() : '';})()") { raw ->
                val st = if (raw == null) "" else raw.trim('"')
                if (st.isEmpty()) return@evaluateJavascript   // this page cannot say: never guess it is stuck
                val parts = st.split("|")
                val secs = parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0
                if (customView != null && secs < 0.5) {
                    val age = SystemClock.uptimeMillis() - fsEnteredAt
                    if (age >= 25000 && fsStallAction == 1) {
                        fsStallAction = 2
                        hideCustomView()
                        webView.evaluateJavascript("window.__tvReloadPlayer && window.__tvReloadPlayer()", null)
                    } else {
                        if (age >= 10000 && fsStallAction == 0) {
                            fsStallAction = 1
                            playerCommand("play", 0)
                        }
                        handler.postDelayed(fsStallCheck, 3000)
                    }
                }
            }
        }
    }

    private fun hideCustomView() {
        val view = customView ?: return
        handler.removeCallbacks(fsStallCheck)
        webView.visibility = View.VISIBLE
        webView.evaluateJavascript("window.__tvFs=false;", null)   // the page's layout timers start again (2.74.0)
        root.removeView(view)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        hideFsOverlay()
        handler.removeCallbacks(ccTick)
        ccTicking = false
        ccView?.visibility = View.GONE
        handler.removeCallbacks(fsNudgeRunnable)
        handler.removeCallbacks(hideControlsRunnable)
        handler.removeCallbacks(fsPulse)
        fsPulseRunning = false
        refreshCursorVisibility()
        playerCtrlPos = 0
        webView.requestFocus()
        handler.postDelayed({ webView.evaluateJavascript("window.__tvFocusBar && window.__tvFocusBar('full')", null) }, 400)
        for (delay in longArrayOf(900L, 2000L, 3500L)) {
            handler.postDelayed({ webView.evaluateJavascript("window.__tvRecoverFocus && window.__tvRecoverFocus(false)", null) }, delay)
        }
        for (delay in longArrayOf(250L, 900L, 1800L)) {
            handler.postDelayed({ webView.evaluateJavascript("window.__tvRefitPlayer && window.__tvRefitPlayer()", null) }, delay)
        }
    }

    // ---------------------------------------------------------------- remote keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (onboardingShowing) {
            if (onboardingView?.handleKey(event) != false) return true
            return super.dispatchKeyEvent(event)
        }
        if (indexPanelOpen && !fullScreenActive()) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) webView.evaluateJavascript("window.__tvIndexBack && window.__tvIndexBack()", null)
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && (playerFocused || fullScreenActive())) {
            armControlsIdleTimer()
        }
        if (event.action == KeyEvent.ACTION_DOWN) metrics.touch()
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_YELLOW,
                KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_BOOKMARK, KeyEvent.KEYCODE_BUTTON_Y -> {
                    val evalJs = if (cursorMode) {
                        "(function(){ var x = window.__tvLastMouseX || 0; var y = window.__tvLastMouseY || 0; var list = document.elementsFromPoint(x, y); return window.__tvMenuKey ? window.__tvMenuKey(list) : (window.__tvToggleCardFavorite ? window.__tvToggleCardFavorite(list) : false); })()"
                    } else {
                        "(function(){ return window.__tvMenuKey ? window.__tvMenuKey(document.activeElement) : (window.__tvToggleCardFavorite ? window.__tvToggleCardFavorite(document.activeElement) : false); })()"
                    }
                    webView.evaluateJavascript(evalJs, null)
                    return true
                }

                KeyEvent.KEYCODE_BACK -> {
                    if (sideMenuOpen) {
                        // Back puts the side menu away before it does anything else.
                        webView.evaluateJavascript("(function(){ return window.__tvMenuClose ? window.__tvMenuClose() : false; })()", null)
                        sideMenuOpen = false
                        return true
                    }
                    if (awaitingLogin && !onboardingShowing) {
                        // Backing out of the login page: the normal signed-out start.
                        exitGuideToSite()
                        return true
                    }
                    if (fsControlsMode && fullScreenActive()) {
                        hideFsOverlay()
                        return true
                    }
                    if (scopeKeyActive("back")) {
                        // Up next is showing: Back stays on this match instead of leaving it.
                        scopeKey("back")
                        return true
                    }
                    if (customView != null) {
                        hideCustomView()
                        return true
                    }
                    if (isPpvFlow(webView.url)) {
                        leavePpv()
                        return true
                    }
                    if (webView.canGoBack()) {
                        webView.goBack()
                        return true
                    }
                }
            }
        }

        // Full screen: Left/Right skip 30 s (60 s while held or with the FF/RW keys), OK plays/pauses.
        // The keys never reach the player itself, so its controls are not stuck in keyboard mode.
        if (fullScreenActive()) {
            if (fsControlsMode) {
                // The button bar is showing: the remote moves between its buttons and OK presses one.
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val onSkip = fsBtns["back"]?.isFocused == true || fsBtns["fwd"]?.isFocused == true
                        val onBell = fsBtns["bell"]?.isFocused == true
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            if (onBell) {
                                bellStep(if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                                fsRepaintBell()
                                showFsBellHint()
                                fullScreenInteraction()
                            } else if (onSkip) {
                                skipStep(if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) 1 else -1)
                                for ((id, btn) in fsBtns) if (id == "back" || id == "fwd") fsSetIcon(btn, id, null)
                                showFsSkipHint()
                                fullScreenInteraction()
                            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                                hideFsOverlay()
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.action == KeyEvent.ACTION_DOWN) fullScreenInteraction()
                        return super.dispatchKeyEvent(event)
                    }
                }
            } else if ((event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER) && scopeKeyActive("ok")) {
                // The StarScope card offers something (skip the entrance, watch it, play the next match now).
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) { scopeKey("ok"); fullScreenInteraction() }
                return true
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) showFsOverlay()
                return true
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val forward = event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                            event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                        val media = event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
                            event.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
                        val step = if (media || event.repeatCount > 0) 60 else 30
                        playerCommand("seek", if (forward) step else -step)
                        fullScreenInteraction()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        playerCommand("toggle", 0)
                        fullScreenInteraction()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    // Never let Up/Down reach the player: they would put its keyboard focus on its own
                    // buttons, where the remote can't leave and its bar never fades.
                    if (event.action == KeyEvent.ACTION_DOWN) fullScreenInteraction()
                    return true
                }
            }
        }

        // Hold OK (about half a second) to turn the on-screen cursor on or off, e.g. to tick a
        // "Verify you are human" box inside the player. A quick press still acts as a normal OK:
        // it is held back until the button is released, then replayed (or tapped at the cursor).
        if ((event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER) &&
            !fullScreenActive()
        ) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) {
                        okPending = true
                        okLongFired = false
                    } else if (okPending && !okLongFired) {
                        okLongFired = true
                        setCursorMode(!cursorMode)
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    val shortPress = okPending && !okLongFired
                    okPending = false
                    okLongFired = false
                    if (shortPress) {
                        if (cursorMode) {
                            clickAtCursor()
                        } else {
                            val t = SystemClock.uptimeMillis()
                            val down = KeyEvent(
                                t, t, KeyEvent.ACTION_DOWN, event.keyCode, 0,
                                event.metaState, event.deviceId, event.scanCode, event.flags, event.source
                            )
                            val up = KeyEvent(
                                t, t + 40, KeyEvent.ACTION_UP, event.keyCode, 0,
                                event.metaState, event.deviceId, event.scanCode, event.flags, event.source
                            )
                            super.dispatchKeyEvent(down)
                            super.dispatchKeyEvent(up)
                        }
                    }
                    return true
                }
            }
        }

        // Focus is inside the video player: Up/Down leave it, Left/Right walk the player's
        // own buttons (sent to the player as Tab / Shift+Tab). OK passes through to the button.
        if (!cursorMode && playerFocused && !fullScreenActive()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        val dir = if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) "down" else "up"
                        webView.evaluateJavascript("window.__tvLeavePlayer && window.__tvLeavePlayer('" + dir + "')", null)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) playerCtrlPos++
                        else if (playerCtrlPos > 1) playerCtrlPos--
                        else return true
                    }
                    val meta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
                    } else 0
                    val tab = KeyEvent(
                        event.downTime, event.eventTime, event.action,
                        KeyEvent.KEYCODE_TAB, event.repeatCount, meta
                    )
                    return super.dispatchKeyEvent(tab)
                }
            }
        }

        if (cursorMode) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (handleCursorKey(event)) return true
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (playerFocused || fullScreenActive()) armControlsIdleTimer()
        if (cursorMode && (event.source and InputDevice.SOURCE_CLASS_POINTER) != 0) {
            if (event.action == MotionEvent.ACTION_HOVER_MOVE) {
                cursorX = event.x
                cursorY = event.y
                updateCursor()
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    // ---------------------------------------------------------------- cursor logic

    private var keyMoveRunning = false
    private val keyState = BooleanArray(4) // UP, DOWN, LEFT, RIGHT
    private var lastKeyTime = 0L

    private fun handleCursorKey(event: KeyEvent): Boolean {
        val idx = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 0
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            KeyEvent.KEYCODE_DPAD_LEFT -> 2
            KeyEvent.KEYCODE_DPAD_RIGHT -> 3
            else -> -1
        }

        if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                clickAtCursor()
            }
            return true
        }

        if (idx < 0) return false

        if (event.action == KeyEvent.ACTION_DOWN) {
            keyState[idx] = true
            lastKeyTime = SystemClock.uptimeMillis()
            if (!keyMoveRunning) {
                keyMoveRunning = true
                handler.post(keyMoveRunnable)
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            keyState[idx] = false
        }
        return true
    }

    private val keyMoveRunnable = object : Runnable {
        override fun run() {
            var any = false
            for (b in keyState) if (b) any = true

            if (!any) {
                keyMoveRunning = false
                return
            }

            val now = SystemClock.uptimeMillis()
            val heldMs = (now - lastKeyTime).coerceAtLeast(0L)

            val speedDp = when {
                heldMs > 1500L -> 28f
                heldMs > 600L -> 16f
                else -> 8f
            }
            val step = speedDp * density

            if (keyState[0]) cursorY -= step
            if (keyState[1]) cursorY += step
            if (keyState[2]) cursorX -= step
            if (keyState[3]) cursorX += step

            val w = root.width.toFloat()
            val h = root.height.toFloat()

            if (cursorY < 0f) {
                cursorY = 0f
                scrollByWeb(0f, -SCROLL_NOTCH)
            } else if (cursorY > h) {
                cursorY = h
                scrollByWeb(0f, SCROLL_NOTCH)
            }
            cursorX = cursorX.coerceIn(0f, w)

            updateCursor()
            handler.postDelayed(this, 16L)
        }
    }

    private fun scrollByWeb(dxNotches: Float, dyNotches: Float) {
        val now = SystemClock.uptimeMillis()
        val p = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val c = MotionEvent.PointerCoords().apply {
            x = cursorX
            y = cursorY
            setAxisValue(MotionEvent.AXIS_VSCROLL, -dyNotches)
            setAxisValue(MotionEvent.AXIS_HSCROLL, dxNotches)
        }
        val ev = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_CLASS_POINTER, 0
        )
        webView.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    private fun clickAtCursor() {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_DOWN,
            cursorX, cursorY, 0
        )
        val up = MotionEvent.obtain(
            now, now + 50, MotionEvent.ACTION_UP,
            cursorX, cursorY, 0
        )
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()

        cursorView.animate()
            .scaleX(0.7f).scaleY(0.7f)
            .setDuration(80)
            .withEndAction {
                cursorView.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            .start()
    }
}


/**
 * Splash progress bar: a gold bar that fills toward ~92% while the page loads (fast at first, then
 * slowing), with the wand riding the tip and a few twinkles trailing behind it. [finish] runs the
 * ending: fill to 100%, a gold flash and a sparkle burst, then calls back so the splash can fade.
 */
private class SplashProgressView(
    context: android.content.Context,
    private val wand: Bitmap,
    private val density: Float,
    private val hotX: Float,
    private val hotY: Float
) : View(context) {

    private var progress = 0f
    private var burst = 0f          // 0..1 sparkle burst at the end
    private var flash = 0f          // 0..1 bar brightening at the end
    private var finishing = false
    private var travel: ValueAnimator? = null
    private val startTime = SystemClock.uptimeMillis()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x55FFB347
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE9A8.toInt() }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB347.toInt() }
    private val wandPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clip = Path()
    private val star = Path()
    private val wandMatrix = Matrix()
    private val rect = RectF()

    // Fixed burst pattern (angle in radians, distance factor, size factor)
    private val particles = Array(14) { i ->
        val a = (i / 14f) * 6.2831855f + (i % 3) * 0.21f
        floatArrayOf(a, 0.55f + (i * 37 % 10) / 14f, 0.55f + (i * 53 % 10) / 16f)
    }

    fun start() {
        travel = ValueAnimator.ofFloat(0f, 0.92f).apply {
            duration = 12000L
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun reset() {
        travel?.cancel()
        progress = 0f
        burst = 0f
        flash = 0f
        finishing = false
        invalidate()
    }

    fun finish(onDone: () -> Unit) {
        if (finishing) return
        finishing = true
        travel?.cancel()
        val from = progress
        ValueAnimator.ofFloat(from, 1f).apply {
            duration = 520L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                flash = ((progress - from) / (1f - from).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    progress = 1f
                    ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 900L
                        addUpdateListener {
                            burst = it.animatedValue as Float
                            invalidate()
                        }
                        addListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                postDelayed({ onDone() }, 250L)
                            }
                        })
                        start()
                    }
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        travel?.cancel()
        super.onDetachedFromWindow()
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float, alpha: Int) {
        if (r <= 0.5f || alpha <= 0) return
        star.reset()
        star.moveTo(cx, cy - r)
        star.quadTo(cx, cy, cx + r, cy)
        star.quadTo(cx, cy, cx, cy + r)
        star.quadTo(cx, cy, cx - r, cy)
        star.quadTo(cx, cy, cx, cy - r)
        star.close()
        sparklePaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawPath(star, sparklePaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cy = height / 2f
        val barH = 10f * density
        val padX = 44f * density
        val barW = w - 2f * padX
        val radius = barH / 2f
        val now = SystemClock.uptimeMillis()

        rect.set(padX, cy - barH / 2f, padX + barW, cy + barH / 2f)

        // Soft gold halo while finishing
        if (flash > 0f) {
            for (i in 3 downTo 1) {
                glowPaint.alpha = (flash * (1f - burst * 0.6f) * 28f / i).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(
                    rect.left - i * 3f * density, rect.top - i * 3f * density,
                    rect.right + i * 3f * density, rect.bottom + i * 3f * density,
                    radius + i * 3f * density, radius + i * 3f * density, glowPaint
                )
            }
        }

        // Track
        canvas.drawRoundRect(rect, radius, radius, trackPaint)
        edgePaint.strokeWidth = 1f * density
        canvas.drawRoundRect(rect, radius, radius, edgePaint)

        // Gold fill, clipped to the rounded track
        val fillW = barW * progress
        if (fillW > 0.5f) {
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            fillPaint.shader = LinearGradient(
                padX, 0f, padX + barW, 0f,
                intArrayOf(0xFFB8741A.toInt(), 0xFFFFB347.toInt(), 0xFFFFD700.toInt(), 0xFFFFF1B0.toInt()),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(padX, rect.top, padX + fillW, rect.bottom, fillPaint)

            // Moving highlight
            val sx = padX + ((now - startTime) % 1100L) / 1100f * (barW + 80f * density) - 80f * density
            shimmerPaint.shader = LinearGradient(
                sx, 0f, sx + 80f * density, 0f,
                intArrayOf(0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(padX, rect.top, padX + fillW, rect.bottom, shimmerPaint)
            canvas.restore()
        }

        val tipX = padX + fillW

        // Twinkles trailing behind the wand while travelling
        if (!finishing || burst < 1f) {
            for (i in 0 until 6) {
                val t = (now - startTime) / 380f + i * 1.7f
                val tw = (Math.sin(t.toDouble()).toFloat() + 1f) / 2f
                val x = tipX - (10f + i * 13f) * density
                if (x > padX) {
                    val y = cy + (if (i % 2 == 0) -1f else 1f) * (7f + (i % 3) * 3f) * density
                    drawSparkle(canvas, x, y, (2f + 3f * tw) * density, (200 * tw * (1f - i / 7f)).toInt())
                }
            }
        }

        // Wand: the star at its top-left tip sits on the end of the fill
        val wandSize = 52f * density
        val bob = Math.sin(((now - startTime) / 260f).toDouble()).toFloat() * 2f * density
        wandMatrix.reset()
        wandMatrix.postScale(wandSize / wand.width, wandSize / wand.height)
        wandMatrix.postTranslate(tipX - hotX * wandSize, cy - hotY * wandSize + bob)
        canvas.drawBitmap(wand, wandMatrix, wandPaint)

        // Sparkle burst at the finish
        if (burst > 0f && burst < 1f) {
            val ease = 1f - (1f - burst) * (1f - burst)
            for (p in particles) {
                val dist = p[1] * 90f * density * ease
                val px = tipX + Math.cos(p[0].toDouble()).toFloat() * dist
                val py = cy + Math.sin(p[0].toDouble()).toFloat() * dist
                val size = p[2] * 9f * density * (1f - burst * 0.7f)
                drawSparkle(canvas, px, py, size, (255 * (1f - burst)).toInt())
            }
            drawSparkle(canvas, tipX, cy, 26f * density * (1f - burst * 0.5f), (255 * (1f - burst)).toInt())
        }

        postInvalidateOnAnimation()
    }
}


/**
 * Page transition overlay view: solid black background with the wand cursor moving in a loop (0s..3s)
 * with trailing sparkles, followed by a sparkle burst (3s..4s). Entire overlay stays up for 5 seconds total.
 */
private class TransitionOverlayView(
    context: android.content.Context,
    private val wand: Bitmap,
    private val density: Float,
    private val hotX: Float,
    private val hotY: Float
) : View(context) {

    private var animStart = 0L
    private var isAnimating = false

    private val wandPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE9A8.toInt() }
    private val wandMatrix = Matrix()
    private val star = Path()

    private val particles = Array(16) { i ->
        val a = (i / 16f) * 6.2831855f + (i % 3) * 0.18f
        floatArrayOf(a, 0.6f + (i * 37 % 10) / 14f, 0.6f + (i * 53 % 10) / 16f)
    }

    fun startAnimation() {
        animStart = SystemClock.uptimeMillis()
        isAnimating = true
        invalidate()
    }

    private fun drawSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float, alpha: Int) {
        if (r <= 0.5f || alpha <= 0) return
        star.reset()
        star.moveTo(cx, cy - r)
        star.quadTo(cx, cy, cx + r, cy)
        star.quadTo(cx, cy, cx, cy + r)
        star.quadTo(cx, cy, cx - r, cy)
        star.quadTo(cx, cy, cx, cy - r)
        star.close()
        sparklePaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawPath(star, sparklePaint)
    }

    override fun onDraw(canvas: Canvas) {
        if (!isAnimating) return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h / 2f
        val now = SystemClock.uptimeMillis()
        val elapsedSec = (now - animStart) / 1000f

        val wandSize = 76f * density

        val xOffset: Float
        val yOffset: Float

        if (elapsedSec < 3.0f) {
            val t = elapsedSec * 2.8f
            xOffset = Math.sin(t.toDouble()).toFloat() * 70f * density
            yOffset = Math.sin((t * 2f).toDouble()).toFloat() * 28f * density
        } else {
            xOffset = 0f
            yOffset = -20f * density
        }

        val wandX = cx + xOffset
        val wandY = cy + yOffset

        // Trailing sparkles behind moving wand
        if (elapsedSec < 3.2f) {
            for (i in 1..8) {
                val lag = i * 0.12f
                val tLag = (elapsedSec - lag).coerceAtLeast(0f) * 2.8f
                val sx = cx + Math.sin(tLag.toDouble()).toFloat() * 70f * density
                val sy = cy + Math.sin((tLag * 2f).toDouble()).toFloat() * 28f * density
                val alpha = (220 * (1f - i / 9f)).toInt()
                val size = (6f - i * 0.6f).coerceAtLeast(2.5f) * density
                drawSparkle(canvas, sx, sy, size, alpha)
            }
        }

        // Draw wand
        wandMatrix.reset()
        wandMatrix.postScale(wandSize / wand.width, wandSize / wand.height)
        wandMatrix.postTranslate(wandX - hotX * wandSize, wandY - hotY * wandSize)
        canvas.drawBitmap(wand, wandMatrix, wandPaint)

        // Sparkle burst at 3s to 4s
        if (elapsedSec in 3.0f..4.2f) {
            val burstProgress = ((elapsedSec - 3.0f) / 1.0f).coerceIn(0f, 1f)
            val ease = 1f - (1f - burstProgress) * (1f - burstProgress)
            for (p in particles) {
                val dist = p[1] * 110f * density * ease
                val px = wandX + Math.cos(p[0].toDouble()).toFloat() * dist
                val py = wandY + Math.sin(p[0].toDouble()).toFloat() * dist
                val size = p[2] * 12f * density * (1f - burstProgress * 0.7f)
                drawSparkle(canvas, px, py, size, (255 * (1f - burstProgress)).toInt())
            }
            drawSparkle(canvas, wandX, wandY, 32f * density * (1f - burstProgress * 0.5f), (255 * (1f - burstProgress)).toInt())
        }

        if (elapsedSec < 5.2f) {
            postInvalidateOnAnimation()
        }
    }
}

// The app follows the device language: Japanese when the TV is set to Japanese, English otherwise.
private var appJa = false
private val isJa: Boolean get() = appJa
private fun tr(en: String, ja: String): String = if (isJa) ja else en

// Unauthenticated experience: a language screen, then seven full-screen guide screens drawn in a
// bold poster style (white and yellow on black, a TV and a remote in a yellow frame). The picture on
// the right of each screen is a small web page in assets/guide (drawings and, on the pointer screen,
// an animation); everything else is native. The first screens keep the splash logo exactly where the
// splash drew it, so the two flow into each other. The last button opens the site's own login page.
private class OnboardingView(
    context: android.content.Context,
    private val density: Float,
    private val onLogin: () -> Unit,
    private val onBrowse: () -> Unit,
    private val onLanguage: (String) -> Unit,
    private val fromMenu: Boolean = false
) : FrameLayout(context) {

    private class Slide(val jp: String, val en: String, val capJp: String, val capEn: String, val art: Int)

    private val slides = listOf(
        Slide("ようこそ。", "Welcome to Stardom World on TV", "リモコンの使い方をご紹介", "A quick tour of your remote.", 0),
        Slide("えらぼう。", "Move around", "矢印で移動 ・ OKで決定 ・ 戻るで前へ", "Arrows move. OK opens. Back returns.", 1),
        Slide("左を押そう。", "Press Left for the menu", "右でリストを開く ・ 左で戻る", "Right opens a list. Left steps back.", 2),
        Slide("言語。", "English or 日本語", "メニュー下部で言語を切り替え", "Language switch at bottom of the menu.", 6),
        Slide("お気に入り。", "Save a favorite", "動画で「オプション」ボタンを押す", "Press Options on a video. Sign-in needed.", 3),
        Slide("長押し。", "Hold OK for a pointer", "もう一度長押しで解除", "Hold again to turn it off.", 4),
        Slide("全画面。", "Full screen", "下でバー ・ 左右でスキップ ・ 戻るで終了", "Down for controls. Left/Right skips. Back exits.", 5)
    )

    private val yellow = 0xFFFFB347.toInt()   // fills
    private val gold = 0xFFF4C242.toInt()     // text and strokes
    private val ink = 0xFF111111.toInt()
    private var index = 0

    // The first screen asks which language to use; the device language is pre-selected.
    private var langStep = true

    private val screenW = context.resources.displayMetrics.widthPixels
    private val screenH = context.resources.displayMetrics.heightPixels
    // One unit is a pixel of the 1280 x 720 design.
    private val u = screenW / 1280f

    private val logoView = android.widget.ImageView(context)
    private val jpView = android.widget.TextView(context)
    private val enView = android.widget.TextView(context)
    private val pill = android.widget.LinearLayout(context)
    private val capJp = android.widget.TextView(context)
    private val capEn = android.widget.TextView(context)
    private val btnRow = android.widget.LinearLayout(context)
    private val skipBtn = android.widget.TextView(context)
    private val backBtn = android.widget.TextView(context)
    private val nextBtn = android.widget.TextView(context)
    private var focused: android.widget.TextView = if (isJa) nextBtn else skipBtn
    private val dots = DotsView(context)
    private val artWeb = android.webkit.WebView(context)
    private val logoH: Int

    private inner class BackdropView(c: android.content.Context) : View(c) {
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x21F4C242 }
        override fun onDraw(canvas: Canvas) {
            val step = 16f * u
            var y = step / 2
            while (y < height) {
                var x = step / 2
                while (x < width) {
                    canvas.drawCircle(x, y, 2f * u, dot)
                    x += step
                }
                y += step
            }
        }
    }

    private inner class DotsView(c: android.content.Context) : View(c) {
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = gold; strokeWidth = 3f * u }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = yellow }
        override fun onDraw(canvas: Canvas) {
            for (k in slides.indices) {
                val cx = (8f + k * 26f) * u
                val cy = height / 2f
                if (k == index) canvas.drawCircle(cx, cy, 8f * u, fill) else canvas.drawCircle(cx, cy, 6.5f * u, ring)
            }
        }
    }

    private fun px(v: Float): Int = (v * u).toInt()

    private fun place(v: View, x: Float, y: Float, w: Int, h: Int) {
        val lp = FrameLayout.LayoutParams(w, h)
        lp.leftMargin = px(x)
        lp.topMargin = px(y)
        v.layoutParams = lp
    }

    private fun fit(tv: android.widget.TextView, text: String, base: Float, maxW: Float) {
        tv.text = text
        var size = base * u
        tv.paint.textSize = size
        val lines = text.split("\n")
        fun widest(): Float { var m = 0f; for (l in lines) m = maxOf(m, tv.paint.measureText(l)); return m }
        while (widest() > maxW * u && size > 12f * u) {
            size -= 2f * u
            tv.paint.textSize = size
        }
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
    }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        addView(BackdropView(context), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        logoView.setImageResource(R.drawable.splash_logo)
        logoView.adjustViewBounds = true
        val ld = logoView.drawable
        val logoW = (screenW * 0.6f).toInt()
        logoH = if (ld != null && ld.intrinsicWidth > 0) logoW * ld.intrinsicHeight / ld.intrinsicWidth else (logoW * 0.25f).toInt()
        addView(logoView, FrameLayout.LayoutParams(logoW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        artWeb.setBackgroundColor(Color.TRANSPARENT)
        artWeb.isFocusable = false
        artWeb.isFocusableInTouchMode = false
        artWeb.isClickable = false
        artWeb.isVerticalScrollBarEnabled = false
        artWeb.isHorizontalScrollBarEnabled = false
        artWeb.overScrollMode = View.OVER_SCROLL_NEVER
        addView(artWeb)

        for (t in listOf(jpView, enView, capJp, capEn)) {
            t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            t.setSingleLine(false)
            t.includeFontPadding = false
        }
        jpView.setSingleLine(true)
        capJp.setSingleLine(true)
        capEn.setSingleLine(true)
        capJp.setTextColor(ink)
        capEn.setTextColor(ink)
        addView(jpView)
        addView(enView)

        pill.orientation = android.widget.LinearLayout.VERTICAL
        pill.setPadding(px(26f), px(16f), px(26f), px(18f))
        val pd = android.graphics.drawable.GradientDrawable()
        pd.setColor(yellow)
        pd.setStroke(px(5f), Color.WHITE)
        pd.cornerRadius = 36f * u
        pill.background = pd
        pill.addView(capJp, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        pill.addView(capEn, android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(6f) })
        addView(pill)

        btnRow.orientation = android.widget.LinearLayout.HORIZONTAL
        btnRow.gravity = Gravity.CENTER_VERTICAL
        btnRow.setPadding(px(6f), px(6f), px(6f), px(6f))
        for (b in listOf(skipBtn, backBtn, nextBtn)) {
            b.setTypeface(b.typeface, android.graphics.Typeface.BOLD)
            b.gravity = Gravity.CENTER
            b.setSingleLine(true)
            b.includeFontPadding = false
            b.setPadding(px(24f), px(10f), px(24f), px(10f))
            btnRow.addView(b, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = px(6f); rightMargin = px(6f) })
        }
        addView(btnRow)
        addView(dots)
        render()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        try {
            removeView(artWeb)
            artWeb.destroy()
        } catch (_: Exception) {
        }
    }

    private fun visibleButtons(): List<android.widget.TextView> = when {
        langStep || index == 0 -> listOf(skipBtn, nextBtn)
        index == slides.size - 1 -> listOf(backBtn, nextBtn)
        else -> listOf(skipBtn, backBtn, nextBtn)
    }

    private fun paintButton(b: android.widget.TextView, isFocused: Boolean) {
        val d = android.graphics.drawable.GradientDrawable()
        d.cornerRadius = 100f * u
        if (isFocused) {
            d.setColor(yellow)
            d.setStroke(px(4f), Color.WHITE)
            b.setTextColor(ink)
        } else {
            d.setColor(Color.TRANSPARENT)
            d.setStroke(px(4f), Color.WHITE)
            b.setTextColor(Color.WHITE)
        }
        b.background = d
    }

    private fun render() {
        val wide = langStep || index == 0
        val s = slides[index]
        // buttons
        if (langStep) {
            skipBtn.text = "English"
            nextBtn.text = "日本語"
        } else {
            skipBtn.text = if (fromMenu) tr("Close", "閉じる") else tr("Skip to log in", "スキップしてログイン")
            backBtn.text = tr("Back", "戻る")
            nextBtn.text = if (index == slides.size - 1) (if (fromMenu) tr("Done", "完了") else tr("Log in", "ログイン")) else tr("Next", "次へ")
        }
        val bs = (if (isJa && !langStep) 19f else 21f) * u
        for (b in listOf(skipBtn, backBtn, nextBtn)) b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, bs)
        val vis = visibleButtons()
        for (b in listOf(skipBtn, backBtn, nextBtn)) b.visibility = if (vis.contains(b)) View.VISIBLE else View.GONE
        if (!vis.contains(focused)) focused = nextBtn
        for (b in listOf(skipBtn, backBtn, nextBtn)) paintButton(b, b === focused)

        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT
        if (wide) {
            logoView.visibility = View.VISIBLE
            artWeb.visibility = View.GONE
            val logoTop = (screenH - logoH) / 2f
            val jpText = if (langStep) "言語。" else s.jp
            jpView.setTextColor(gold)
            jpView.gravity = Gravity.CENTER
            fit(jpView, jpText, 100f, 1100f)
            place(jpView, 0f, 0f, screenW, wrap)
            (jpView.layoutParams as FrameLayout.LayoutParams).topMargin = (logoTop - 190f * u).toInt().coerceAtLeast(px(8f))
            enView.setTextColor(Color.WHITE)
            enView.gravity = Gravity.CENTER
            fit(enView, if (langStep) "Language" else s.en, 36f, 1100f)
            place(enView, 0f, 0f, screenW, wrap)
            val enTop = (logoTop + logoH + 10f * u).toInt()
            (enView.layoutParams as FrameLayout.LayoutParams).topMargin = enTop
            fit(capJp, if (langStep) "言語を選択してください" else s.capJp, 24f, 700f)
            fit(capEn, if (langStep) "Choose your language" else s.capEn, 20f, 700f)
            capJp.gravity = Gravity.CENTER
            capEn.gravity = Gravity.CENTER
            place(pill, 260f, 0f, px(760f), wrap)
            (pill.layoutParams as FrameLayout.LayoutParams).topMargin = enTop + px(52f)
            if (langStep) {
                dots.visibility = View.GONE
                place(btnRow, 0f, 0f, screenW, wrap)
                (btnRow.layoutParams as FrameLayout.LayoutParams).apply { topMargin = 0; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; bottomMargin = px(28f) }
                btnRow.gravity = Gravity.CENTER
            } else {
                dots.visibility = View.VISIBLE
                place(dots, 90f, 0f, px(7 * 26f), px(24f))
                (dots.layoutParams as FrameLayout.LayoutParams).apply { gravity = Gravity.BOTTOM; bottomMargin = px(44f) }
                place(btnRow, 0f, 0f, wrap, wrap)
                (btnRow.layoutParams as FrameLayout.LayoutParams).apply { topMargin = 0; leftMargin = 0; rightMargin = px(84f); gravity = Gravity.BOTTOM or Gravity.END; bottomMargin = px(30f) }
                btnRow.gravity = Gravity.CENTER_VERTICAL
            }
        } else {
            logoView.visibility = View.GONE
            jpView.setTextColor(Color.WHITE)
            jpView.gravity = Gravity.START
            fit(jpView, s.jp, 74f, 470f)
            place(jpView, 60f, 56f, px(470f), wrap)
            enView.setTextColor(gold)
            enView.gravity = Gravity.START
            fit(enView, s.en, 30f, 470f)
            place(enView, 60f, 146f, px(470f), wrap)
            capJp.gravity = Gravity.START
            capEn.gravity = Gravity.START
            fit(capJp, s.capJp, 25f, 426f)
            fit(capEn, s.capEn, 21f, 426f)
            place(pill, 60f, 350f, px(480f), wrap)
            place(btnRow, 56f, 556f, wrap, wrap)
            btnRow.gravity = Gravity.CENTER_VERTICAL
            dots.visibility = View.VISIBLE
            place(dots, 66f, 648f, px(7 * 26f), px(24f))
            place(artWeb, 550f, 50f, px(700f), px(620f))
            artWeb.visibility = View.VISIBLE
            val url = "file:///android_asset/guide/art_" + s.art + ".html"
            if (artWeb.tag != url) {
                artWeb.tag = url
                artWeb.loadUrl(url)
            }
        }
        dots.invalidate()
    }

    private fun moveFocus(step: Int) {
        val list = visibleButtons()
        val i = list.indexOf(focused).coerceAtLeast(0)
        focused = list[(i + step).coerceIn(0, list.size - 1)]
        render()
    }

    private fun activate() {
        if (langStep) {
            onLanguage(if (focused === skipBtn) "en" else "ja")
            langStep = false
            index = 0
            focused = nextBtn
            render()
            return
        }
        when {
            focused === skipBtn -> onLogin()
            focused === backBtn -> { index -= 1; render() }
            else -> if (index >= slides.size - 1) onLogin() else { index += 1; render() }
        }
    }

    fun handleKey(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveFocus(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveFocus(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> activate()
            KeyEvent.KEYCODE_BACK -> when {
                langStep -> onBrowse()
                index > 0 -> { index -= 1; render() }
                else -> { langStep = true; focused = if (isJa) nextBtn else skipBtn; render() }
            }
        }
        return true
    }
}
