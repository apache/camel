/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.tamboui.buffer.Buffer;
import dev.tamboui.buffer.Cell;
import dev.tamboui.css.Styleable;
import dev.tamboui.css.engine.StyleEngine;
import dev.tamboui.layout.Rect;
import dev.tamboui.style.Color;
import dev.tamboui.style.Style;
import dev.tamboui.widgets.syntax.SyntaxTheme;
import dev.tamboui.widgets.syntax.TokenType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Central semantic theme for the Camel TUI. Call sites reference intent (accent, border, success, ...) so the concrete
 * palette lives in one place. Values are resolved from CSS stylesheets ({@code dark.tcss} / {@code light.tcss}) through
 * a shared {@link StyleEngine}; the active stylesheet can be switched at runtime and is persisted to user config.
 * <p/>
 * Palette policy: the brand accent is Camel orange (truecolor), used for accent tokens, focused borders, and titles.
 * Status colors use explicit truecolor hex values in both themes (no ANSI names); accent-bg/hint-key/selection keep
 * plain white/black foregrounds. Fallbacks mirror {@code dark.tcss}. If a stylesheet is missing or malformed, the
 * facade falls back to the built-in palette below and logs once, so a cosmetic failure never crashes the TUI.
 * <p/>
 * The shell (F6) and AI (F8) panels can be drawn with a theme of their own, the panel theme: {@link #inPanel(Runnable)}
 * resolves every token from it on the drawing thread while a panel is drawn.
 */
public final class Theme {

    /** Camel brand orange. */
    static final Color ACCENT = Color.rgb(0xF6, 0x91, 0x23);

    /** The {@code --panel-theme} value that draws the shell and AI panels with the main theme. */
    static final String PANEL_THEME_SAME = "same";

    private static final Logger LOG = LoggerFactory.getLogger(Theme.class);

    private static final String PROP_KEY = "camel.tui.theme";

    // Fallback palette mirrors the dark stylesheet, used when CSS is unavailable.
    private static final Style FALLBACK_ACCENT_BG = Style.EMPTY.fg(Color.WHITE).bg(ACCENT).bold();
    private static final Style FALLBACK_HINT_KEY = Style.EMPTY.fg(Color.BLACK).bg(ACCENT).bold();
    private static final Style FALLBACK_BORDER = Style.EMPTY.fg(Color.rgb(0x50, 0x50, 0x50));
    private static final Style FALLBACK_BORDER_FOCUSED = Style.EMPTY.fg(ACCENT);
    private static final Style FALLBACK_TITLE = Style.EMPTY.fg(ACCENT).bold();
    private static final Style FALLBACK_SUCCESS = Style.EMPTY.fg(Color.rgb(0x4E, 0xC9, 0xB0));
    private static final Style FALLBACK_WARNING = Style.EMPTY.fg(Color.rgb(0xDC, 0xDC, 0xAA));
    private static final Style FALLBACK_ERROR = Style.EMPTY.fg(Color.rgb(0xF4, 0x87, 0x71));
    private static final Style FALLBACK_MUTED = Style.EMPTY.fg(Color.rgb(0x80, 0x80, 0x80));
    private static final Style FALLBACK_SELECTION = Style.EMPTY.fg(Color.WHITE).bg(Color.rgb(0x26, 0x4F, 0x78)).bold();
    private static final Style FALLBACK_INFO = Style.EMPTY.fg(Color.rgb(0x9C, 0xDC, 0xFE));
    private static final Style FALLBACK_NOTICE = Style.EMPTY.fg(Color.rgb(0xC5, 0x86, 0xC0));
    private static final Color FALLBACK_ZEBRA = Color.rgb(0x25, 0x25, 0x25);
    private static final Color FALLBACK_BASE_BG = Color.rgb(0x1E, 0x1E, 0x1E);
    private static final Color FALLBACK_BASE_FG = Color.rgb(0xD4, 0xD4, 0xD4);

    // Content token fallbacks (dark-theme defaults).
    private static final Style FALLBACK_LABEL = Style.EMPTY.fg(Color.rgb(0xDC, 0xDC, 0xAA));
    private static final Style FALLBACK_CHANGE = Style.EMPTY.fg(Color.rgb(0xDC, 0xDC, 0xAA));
    private static final Style FALLBACK_SEARCH_MATCH = Style.EMPTY.fg(Color.BLACK).bg(Color.rgb(0xDC, 0xDC, 0xAA));
    private static final Style FALLBACK_MNEMONIC = Style.EMPTY.fg(Color.rgb(0xDC, 0xDC, 0xAA)).bold().underlined();
    private static final Style FALLBACK_DIFF_ADDED = Style.EMPTY.fg(Color.BLACK).bg(Color.rgb(0x4E, 0xC9, 0xB0)).bold();
    private static final Style FALLBACK_DIFF_MODIFIED = Style.EMPTY.fg(Color.BLACK).bg(Color.rgb(0x56, 0x9C, 0xD6)).bold();
    private static final Style FALLBACK_DIFF_REMOVED = Style.EMPTY.fg(Color.LIGHT_RED);

    // Diagram token fallbacks (dark-theme defaults).
    private static final Color FALLBACK_DIAGRAM_BORDER = Color.rgb(0x80, 0x80, 0x80);
    private static final Color FALLBACK_DIAGRAM_ID = FALLBACK_BASE_FG;
    private static final Color FALLBACK_DIAGRAM_FROM = Color.rgb(0x4E, 0xC9, 0xB0);
    private static final Color FALLBACK_DIAGRAM_TO = Color.rgb(0x56, 0xB6, 0xC2);
    private static final Color FALLBACK_DIAGRAM_CHOICE = Color.rgb(0xDC, 0xDC, 0xAA);
    private static final Color FALLBACK_DIAGRAM_ACTION = Color.rgb(0xC5, 0x86, 0xC0);
    private static final Color FALLBACK_DIAGRAM_EIP = Color.rgb(0x89, 0x57, 0xE5);
    private static final Color FALLBACK_DIAGRAM_DEFAULT = Color.rgb(0x80, 0x80, 0x80);

    private static final String[] REQUIRED_TOKENS = {
            "accent", "accent-bg", "hint-key", "border", "border-focused", "title",
            "success", "warning", "error", "muted", "selection", "info", "notice",
            "row-alt", "base-bg", "base-fg",
            "label", "change", "search-match", "mnemonic",
            "diagram-border", "diagram-id", "diagram-from", "diagram-to",
            "diagram-choice", "diagram-action", "diagram-eip", "diagram-default"
    };

    private static final Map<String, Style> CACHE = new HashMap<>();
    private static final Map<String, Color> COLOR_CACHE = new HashMap<>();

    private static boolean initialized;
    private static boolean persistedModeLoaded;
    private static boolean stylesheetFallbackLogged;
    private static boolean tokenFallbackLogged;
    private static boolean persistedReadFallbackLogged;
    private static boolean persistedWriteFallbackLogged;
    private static boolean testMode;
    private static StyleEngine engine;
    private static ThemeMode mode = ThemeMode.DARK;
    private static ThemeMode previewOriginal;
    /** The theme of the shell (F6) and AI (F8) panels; null when they are drawn with the main theme. */
    private static volatile Palette panelPalette;
    /** The palette tokens resolve against on this thread while {@link #inPanel(Runnable)} runs. */
    private static final ThreadLocal<Palette> SCOPE = new ThreadLocal<>();

    private Theme() {
    }

    public static synchronized Color accent() {
        StyleEngine e = activeEngine();
        if (e == null) {
            return ACCENT;
        }
        try {
            return e.resolve(new Token("accent")).foreground().orElse(ACCENT);
        } catch (RuntimeException ex) {
            logTokenFallbackOnce(ex);
            return ACCENT;
        }
    }

    /**
     * Subtle alternating-row background for zebra striping. Theme-aware (dark gray on dark, light gray on light) so
     * stripes stay readable on both terminals. Applied at the row level so it never overrides the selection highlight.
     */
    public static synchronized Color zebra() {
        StyleEngine e = activeEngine();
        if (e == null) {
            return FALLBACK_ZEBRA;
        }
        try {
            return e.resolve(new Token("row-alt")).background().orElse(FALLBACK_ZEBRA);
        } catch (RuntimeException ex) {
            logTokenFallbackOnce(ex);
            return FALLBACK_ZEBRA;
        }
    }

    /**
     * Base background color for the main content area. Theme-aware (dark on dark mode, white on light mode).
     */
    public static Color baseBg() {
        StyleEngine e = activeEngine();
        if (e == null) {
            return FALLBACK_BASE_BG;
        }
        try {
            return e.resolve(new Token("base-bg")).background().orElse(FALLBACK_BASE_BG);
        } catch (RuntimeException ex) {
            logTokenFallbackOnce(ex);
            return FALLBACK_BASE_BG;
        }
    }

    /**
     * Base foreground color for normal text. Theme-aware (light gray on dark mode, dark gray on light mode).
     */
    public static Color baseFg() {
        StyleEngine e = activeEngine();
        if (e == null) {
            return FALLBACK_BASE_FG;
        }
        try {
            return e.resolve(new Token("base-fg")).foreground().orElse(FALLBACK_BASE_FG);
        } catch (RuntimeException ex) {
            logTokenFallbackOnce(ex);
            return FALLBACK_BASE_FG;
        }
    }

    /** White-on-orange: active tab highlight. */
    public static Style accentBg() {
        return style("accent-bg", FALLBACK_ACCENT_BG);
    }

    /** Black-on-orange chip: key hints in footers and prompts. */
    public static Style hintKey() {
        return style("hint-key", FALLBACK_HINT_KEY);
    }

    /** Dim border for unfocused panels. */
    public static Style border() {
        return style("border", FALLBACK_BORDER);
    }

    /** Orange border for the focused panel. */
    public static Style borderFocused() {
        return style("border-focused", FALLBACK_BORDER_FOCUSED);
    }

    /** Panel and border titles. */
    public static Style title() {
        return style("title", FALLBACK_TITLE);
    }

    public static Style success() {
        return style("success", FALLBACK_SUCCESS);
    }

    public static Style warning() {
        return style("warning", FALLBACK_WARNING);
    }

    public static Style error() {
        return style("error", FALLBACK_ERROR);
    }

    public static Style muted() {
        return style("muted", FALLBACK_MUTED);
    }

    /** Row/selection highlight (matches the existing list highlight). */
    public static Style selectionBg() {
        return style("selection", FALLBACK_SELECTION);
    }

    /** Informational accent (header integration count, integration name text, popup prompts). */
    public static Style info() {
        return style("info", FALLBACK_INFO);
    }

    /** Secondary accent (header infra / selected). */
    public static Style notice() {
        return style("notice", FALLBACK_NOTICE);
    }

    /** Secondary accent for field labels, section headers, key hints, and popup titles. */
    public static Style label() {
        return style("label", FALLBACK_LABEL);
    }

    /** Changed-value indicator in trace diffs. */
    public static Style change() {
        return style("change", FALLBACK_CHANGE);
    }

    /** Search/find match highlight (foreground + background). */
    public static Style searchMatch() {
        return style("search-match", FALLBACK_SEARCH_MATCH);
    }

    /** Keyboard shortcut mnemonic in tab headers and menus (bold + underlined). */
    public static Style mnemonic() {
        return style("mnemonic", FALLBACK_MNEMONIC);
    }

    public static Style diffAdded() {
        return style("diff-added", FALLBACK_DIFF_ADDED);
    }

    public static Style diffModified() {
        return style("diff-modified", FALLBACK_DIFF_MODIFIED);
    }

    public static Style diffRemoved() {
        return style("diff-removed", FALLBACK_DIFF_REMOVED);
    }

    /** Theme-aware markdown styles for MarkdownView headings and other elements. */
    public static dev.tamboui.markdown.MarkdownStyles markdownStyles() {
        return markdownStylesBuilder().build();
    }

    /**
     * Markdown styles for the AI chat conversation. The user's question is rendered as a blockquote, so the blockquote
     * becomes an accent-coloured gutter bar with bold text that marks where each new turn starts, while the answer that
     * follows is plain markdown.
     */
    public static dev.tamboui.markdown.MarkdownStyles chatMarkdownStyles() {
        return markdownStylesBuilder()
                .blockquotePrefix("\u258e")
                .blockquote(Style.EMPTY.fg(accent()).bold())
                .horizontalRule(Style.EMPTY.dim())
                .build();
    }

    private static dev.tamboui.markdown.MarkdownStyles.Builder markdownStylesBuilder() {
        return dev.tamboui.markdown.MarkdownStyles.builder()
                .heading(1, label().bold())
                .heading(2, label().bold())
                .heading(3, label().bold())
                .inlineCode(Style.EMPTY.fg(accent()))
                .codeBlock(muted())
                .listMarker(Style.EMPTY.fg(accent()))
                .link(Style.EMPTY.fg(accent()).underlined());
    }

    /**
     * Theme-aware syntax highlighting palette for fenced code blocks in MarkdownView. Uses the same optional
     * {@code syntax-*} stylesheet tokens as {@link SyntaxHighlighter}, so the Source tab and markdown code blocks
     * agree.
     */
    public static synchronized SyntaxTheme syntaxTheme() {
        return SyntaxTheme.builder()
                .token(TokenType.COMMENT, syntaxCommentStyle())
                .token(TokenType.KEYWORD, syntaxKeywordStyle())
                .token(TokenType.TYPE, syntaxTypeStyle())
                .token(TokenType.STRING, syntaxStringStyle())
                .token(TokenType.NUMBER, syntaxConstantStyle())
                .token(TokenType.CONSTANT, syntaxConstantStyle())
                .token(TokenType.FUNCTION, syntaxFunctionStyle())
                .token(TokenType.ANNOTATION, syntaxFunctionStyle())
                .token(TokenType.TAG, syntaxKeywordStyle())
                .token(TokenType.ATTRIBUTE, syntaxFunctionStyle())
                .build();
    }

    // ---- Syntax highlighting colors ----
    //
    // Optional stylesheet tokens: a theme may define #syntax-comment, #syntax-string, #syntax-keyword,
    // #syntax-function, #syntax-type, #syntax-constant and #syntax-text to give code its own look (e.g. the
    // Turbo Pascal theme). Themes that omit them fall back to the Monokai (dark) or GitHub-inspired (light)
    // palettes in SyntaxHighlighter.

    /** Syntax color for comments. */
    public static synchronized Color syntaxComment() {
        return color("syntax-comment",
                isDark() ? SyntaxHighlighter.MONOKAI_COMMENT : SyntaxHighlighter.LIGHT_COMMENT);
    }

    /** Syntax color for string literals and values. */
    public static synchronized Color syntaxString() {
        return color("syntax-string",
                isDark() ? SyntaxHighlighter.MONOKAI_STRING : SyntaxHighlighter.LIGHT_STRING);
    }

    /** Syntax color for keywords, YAML/properties keys and XML tags. */
    public static synchronized Color syntaxKeyword() {
        return color("syntax-keyword",
                isDark() ? SyntaxHighlighter.MONOKAI_KEYWORD : SyntaxHighlighter.LIGHT_KEYWORD);
    }

    /** Syntax color for functions, annotations and XML attribute names. */
    public static synchronized Color syntaxFunction() {
        return color("syntax-function",
                isDark() ? SyntaxHighlighter.MONOKAI_FUNCTION : SyntaxHighlighter.LIGHT_FUNCTION);
    }

    /** Syntax color for types. */
    public static synchronized Color syntaxType() {
        return color("syntax-type",
                isDark() ? SyntaxHighlighter.MONOKAI_TYPE : SyntaxHighlighter.LIGHT_TYPE);
    }

    /** Syntax color for numbers, booleans, null and entities. */
    public static synchronized Color syntaxConstant() {
        return color("syntax-constant",
                isDark() ? SyntaxHighlighter.MONOKAI_CONSTANT : SyntaxHighlighter.LIGHT_CONSTANT);
    }

    /** Syntax color for plain code text such as separators. */
    public static synchronized Color syntaxText() {
        return color("syntax-text",
                isDark() ? SyntaxHighlighter.MONOKAI_TEXT : SyntaxHighlighter.LIGHT_TEXT);
    }

    // ---- Syntax highlighting styles ----
    //
    // The syntax color plus any text-style the token sets (bold, italic, dim, underline), so a theme without colors to
    // spare can tell code apart by weight, as the Monochrome and CRT themes do.

    /** Syntax style for comments. */
    public static synchronized Style syntaxCommentStyle() {
        return syntaxStyle("syntax-comment", syntaxComment());
    }

    /** Syntax style for string literals and values. */
    public static synchronized Style syntaxStringStyle() {
        return syntaxStyle("syntax-string", syntaxString());
    }

    /** Syntax style for keywords, YAML/properties keys and XML tags. */
    public static synchronized Style syntaxKeywordStyle() {
        return syntaxStyle("syntax-keyword", syntaxKeyword());
    }

    /** Syntax style for functions, annotations and XML attribute names. */
    public static synchronized Style syntaxFunctionStyle() {
        return syntaxStyle("syntax-function", syntaxFunction());
    }

    /** Syntax style for types. */
    public static synchronized Style syntaxTypeStyle() {
        return syntaxStyle("syntax-type", syntaxType());
    }

    /** Syntax style for numbers, booleans, null and entities. */
    public static synchronized Style syntaxConstantStyle() {
        return syntaxStyle("syntax-constant", syntaxConstant());
    }

    /** Syntax style for plain code text such as separators. */
    public static synchronized Style syntaxTextStyle() {
        return syntaxStyle("syntax-text", syntaxText());
    }

    private static Style syntaxStyle(String id, Color color) {
        return style(id, Style.EMPTY).fg(color);
    }

    /**
     * Text an AI wrote shown among facts from the sources and the runtime, such as a route description suggested by the
     * AI project overview (CAMEL-25143): italic in the optional {@code ai-assisted} color, else the theme's notice
     * color, so the user learns to tell it apart.
     */
    public static synchronized Style aiAssisted() {
        return Style.EMPTY.fg(color("ai-assisted", color("notice", Color.rgb(0xC5, 0x86, 0xC0)))).italic();
    }

    /** Diagram box-drawing border color. */
    public static synchronized Color diagramBorder() {
        return color("diagram-border", FALLBACK_DIAGRAM_BORDER);
    }

    /** Route ID text color in diagrams. */
    public static synchronized Color diagramId() {
        return color("diagram-id", FALLBACK_DIAGRAM_ID);
    }

    /** Diagram color for "from" EIP nodes. */
    public static synchronized Color diagramFrom() {
        return color("diagram-from", FALLBACK_DIAGRAM_FROM);
    }

    /** Diagram color for "to", "enrich", marshal, and transform EIP nodes. */
    public static synchronized Color diagramTo() {
        return color("diagram-to", FALLBACK_DIAGRAM_TO);
    }

    /** Diagram color for "choice"/"when"/"otherwise" EIP nodes. */
    public static synchronized Color diagramChoice() {
        return color("diagram-choice", FALLBACK_DIAGRAM_CHOICE);
    }

    /** Diagram color for "bean"/"process"/"log"/"script" EIP nodes. */
    public static synchronized Color diagramAction() {
        return color("diagram-action", FALLBACK_DIAGRAM_ACTION);
    }

    /** Diagram color for routing EIPs (split, aggregate, multicast, etc.). */
    public static synchronized Color diagramEip() {
        return color("diagram-eip", FALLBACK_DIAGRAM_EIP);
    }

    /**
     * Diagram color for the edges of an integration: the endpoints of remote systems, where messages come in or leave
     * (CAMEL-25161). Optional: a theme may define #diagram-external, else the info color is used, so the edges stand
     * out from the steps.
     */
    public static synchronized Color diagramExternal() {
        return color("diagram-external", info().fg().orElse(FALLBACK_DIAGRAM_TO));
    }

    /** Diagram fallback color for unknown EIP types. */
    public static synchronized Color diagramDefault() {
        return color("diagram-default", FALLBACK_DIAGRAM_DEFAULT);
    }

    /** The active theme mode: {@code "dark"} or {@code "light"}. */
    public static String mode() {
        engine();
        return mode.id();
    }

    /**
     * Fills cells that still have no explicit fg/bg after widget rendering with {@link #baseBg()} and
     * {@link #baseFg()}. TamboUI clears the buffer to {@link Cell#EMPTY} each frame; when bg is unset the terminal
     * falls back to its own default (usually black). Only patches missing colors so selection highlights, zebra
     * stripes, and other widget backgrounds are preserved.
     */
    static void applyBaseColors(Buffer buffer, Rect area) {
        Color baseBg = baseBg();
        Color baseFg = baseFg();
        Rect intersection = buffer.area().intersection(area);
        for (int y = intersection.top(); y < intersection.bottom(); y++) {
            for (int x = intersection.left(); x < intersection.right(); x++) {
                Cell cell = buffer.get(x, y);
                if (cell.isContinuation()) {
                    continue;
                }
                Style style = cell.style();
                Color cellBg = style.bg().orElse(null);
                Color cellFg = style.fg().orElse(null);
                if (cellBg == null || cellFg == null) {
                    Style patch = Style.EMPTY;
                    if (cellBg == null) {
                        patch = patch.bg(baseBg);
                    }
                    if (cellFg == null) {
                        patch = patch.fg(baseFg);
                    }
                    buffer.set(x, y, cell.patchStyle(patch));
                }
            }
        }
    }

    /** True if the active mode is dark; inside {@link #inPanel(Runnable)}, if the panel theme is. */
    public static boolean isDark() {
        Palette scoped = SCOPE.get();
        if (scoped != null) {
            return !scoped.mode.isLight();
        }
        engine();
        return !mode.isLight();
    }

    /**
     * Sets the theme the shell (F6) and AI (F8) panels are drawn with, so they stand apart from the tabs. {@code null},
     * {@code same} or an unknown id draws them with the main theme. Nothing is persisted here: the Panel Theme setting
     * and {@code --panel-theme} decide what is passed.
     */
    public static synchronized void setPanelTheme(String modeId) {
        ThemeMode next = ThemeMode.parse(modeId).orElse(null);
        Palette current = panelPalette;
        if (next == null) {
            panelPalette = null;
        } else if (current == null || current.mode != next) {
            panelPalette = new Palette(next, panelEngine(next));
        }
    }

    /** The id of the panel theme, or {@code null} when the panels are drawn with the main theme. */
    public static String panelTheme() {
        Palette palette = panelPalette;
        return palette != null ? palette.mode.id() : null;
    }

    /**
     * Runs the drawing of a panel with the panel theme: every token resolved on this thread while it runs comes from
     * the panel theme, so everything the panel draws (its frame, text, markdown and code) takes that theme. Other
     * threads keep the main theme. Without a panel theme it just runs.
     */
    static void inPanel(Runnable drawing) {
        Palette palette = panelPalette;
        Palette outer = SCOPE.get();
        if (palette == null || palette == outer) {
            drawing.run();
            return;
        }
        SCOPE.set(palette);
        try {
            drawing.run();
        } finally {
            if (outer != null) {
                SCOPE.set(outer);
            } else {
                SCOPE.remove();
            }
        }
    }

    /** Cycle to the next theme in declaration order, persist it (outside test mode), and activate it. */
    public static synchronized String toggle() {
        ThemeMode next = mode.next();
        if (!testMode) {
            persist(next);
        }
        activate(next, false);
        return next.id();
    }

    /** Apply a theme as a live preview without persisting. Saves the original mode on the first call in a sequence. */
    public static synchronized void preview(String modeId) {
        if (previewOriginal == null) {
            previewOriginal = mode;
        }
        activate(ThemeMode.parseOrDefault(modeId), false);
    }

    /** Restore the theme that was active before previewing started. No-op if not previewing. */
    public static synchronized void revertPreview() {
        if (previewOriginal != null) {
            ThemeMode original = previewOriginal;
            previewOriginal = null;
            activate(original, false);
        }
    }

    /** Persist the currently previewed theme and clear the preview state. */
    public static synchronized void confirmPreview() {
        previewOriginal = null;
        if (!testMode) {
            persist(mode);
        }
    }

    /** The persisted theme mode id (unaffected by an in-progress preview). */
    public static synchronized String persistedMode() {
        return previewOriginal != null ? previewOriginal.id() : mode.id();
    }

    /** Apply and persist a specific theme. For programmatic / MCP use. */
    public static synchronized String setTheme(String modeId) {
        ThemeMode next = ThemeMode.parseOrDefault(modeId);
        if (!testMode) {
            persist(next);
        }
        activate(next, false);
        return next.id();
    }

    /**
     * Activate a specific mode without persisting. Unknown values fall back to dark.
     * <p/>
     * Test-only entry point: unlike {@link #applyStartupMode(String)}, this does not mark the persisted preference as
     * loaded, so outside test mode a later {@link #engine()} re-initialization can still overwrite the mode with
     * whatever is on disk.
     */
    public static synchronized void setMode(String newMode) {
        activate(ThemeMode.parseOrDefault(newMode), false);
    }

    /**
     * Applies a CLI-selected theme for this process only. Marks the persisted preference as already loaded so the value
     * from {@code --theme} wins over {@code camel.tui.theme} in user config.
     *
     * @throws IllegalArgumentException if {@code newMode} is not a known theme mode; callers should normally validate
     *                                  with {@link #isValidMode(String)} first to report a friendlier CLI error.
     */
    public static synchronized void applyStartupMode(String newMode) {
        ThemeMode parsed = ThemeMode.parse(newMode)
                .orElseThrow(() -> new IllegalArgumentException("Unknown Camel TUI theme mode: " + newMode));
        activate(parsed, true);
    }

    /** Reads the saved theme again, as the settings are now the default ones (--defaults). */
    static synchronized void reloadSavedMode() {
        persistedModeLoaded = false;
        activate(ThemeMode.DARK, false);
    }

    /** Whether {@code value} parses to a known theme mode. */
    public static boolean isValidMode(String value) {
        return ThemeMode.parse(value).isPresent();
    }

    /** Test hook: enable in-memory-only mode so tests never touch user config files. */
    public static synchronized void resetForTesting() {
        resetForTesting(true);
    }

    /**
     * Test hook like {@link #resetForTesting()}, but lets the caller keep {@code testMode} disabled so a test can
     * exercise the real persistence path (disk read/write) against an isolated home directory.
     */
    public static synchronized void resetForTesting(boolean testModeValue) {
        testMode = testModeValue;
        stylesheetFallbackLogged = false;
        tokenFallbackLogged = false;
        persistedReadFallbackLogged = false;
        persistedWriteFallbackLogged = false;
        persistedModeLoaded = false;
        previewOriginal = null;
        CACHE.clear();
        COLOR_CACHE.clear();
        engine = null;
        initialized = false;
        mode = ThemeMode.DARK;
        panelPalette = null;
        SCOPE.remove();
    }

    private static synchronized void activate(ThemeMode newMode, boolean cliOverride) {
        mode = newMode;
        if (cliOverride) {
            persistedModeLoaded = true;
        }
        CACHE.clear();
        COLOR_CACHE.clear();
        engine = null;
        initialized = false;
        engine();
    }

    private static synchronized Color color(String id, Color fallback) {
        Palette scoped = SCOPE.get();
        StyleEngine e = scoped != null ? scoped.engine : engine();
        if (e == null) {
            return fallback;
        }
        Map<String, Color> cache = scoped != null ? scoped.colors : COLOR_CACHE;
        Color cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        try {
            // A token the stylesheet does not define resolves to the fallback; that is cached too because the
            // stylesheet cannot change without activate() clearing the cache (a panel palette is replaced instead).
            Color resolved = e.resolve(new Token(id)).foreground().orElse(fallback);
            cache.put(id, resolved);
            return resolved;
        } catch (RuntimeException ex) {
            // Not cached: a transient resolution failure must not permanently lock this token to the fallback.
            logTokenFallbackOnce(ex);
            return fallback;
        }
    }

    private static synchronized Style style(String id, Style fallback) {
        Palette scoped = SCOPE.get();
        StyleEngine e = scoped != null ? scoped.engine : engine();
        if (e == null) {
            return fallback;
        }
        Map<String, Style> cache = scoped != null ? scoped.styles : CACHE;
        Style cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        try {
            Style resolved = e.resolve(new Token(id)).toStyle();
            cache.put(id, resolved);
            return resolved;
        } catch (RuntimeException ex) {
            // Not cached: a transient resolution failure must not permanently lock this token to the fallback.
            logTokenFallbackOnce(ex);
            return fallback;
        }
    }

    private static synchronized StyleEngine engine() {
        if (initialized) {
            return engine;
        }
        initialized = true;
        if (!testMode && !persistedModeLoaded) {
            ThemeMode[] loaded = { ThemeMode.DARK };
            if (tryLoadPersistedMode(loaded)) {
                // Only mark as loaded on success (including "nothing persisted yet"). A read failure leaves this
                // false so the next reinitialization gets another chance instead of pinning the session forever.
                mode = loaded[0];
                persistedModeLoaded = true;
            }
        }
        try {
            engine = createEngine(mode);
        } catch (Exception ex) {
            engine = null;
            logStylesheetFallbackOnce(ex);
        }
        return engine;
    }

    /** The engine tokens resolve against on this thread: the panel theme's inside {@link #inPanel}, else the main. */
    private static StyleEngine activeEngine() {
        Palette scoped = SCOPE.get();
        return scoped != null ? scoped.engine : engine();
    }

    /** The panel theme's engine, or null so its tokens take the built-in palette, as the main theme does. */
    private static StyleEngine panelEngine(ThemeMode themeMode) {
        try {
            return createEngine(themeMode);
        } catch (Exception ex) {
            logStylesheetFallbackOnce(ex);
            return null;
        }
    }

    private static StyleEngine createEngine(ThemeMode themeMode) throws IOException {
        StyleEngine e = StyleEngine.create();
        String stylesheet = themeMode.id();
        // Read CSS content via Theme's own classloader instead of delegating
        // to StyleEngine.loadStylesheet() which uses StyleEngine.class.getClassLoader().
        // Under parallel test execution the two classloaders can diverge, causing
        // intermittent "resource not found" failures in CI.
        String cssContent = loadCssResource(themeMode.stylesheetResource());
        e.addStylesheet(stylesheet, cssContent);
        e.setActiveStylesheet(stylesheet);
        validateTokens(e, stylesheet);
        return e;
    }

    /**
     * Reads a CSS resource from the classpath using this class's own classloader, which in the normal Camel
     * class-loading hierarchy has access to project resources. Falls back to the thread-context classloader when the
     * primary lookup returns null (e.g., in OSGi or custom classloader setups) or when the class is bootstrap-loaded.
     */
    private static String loadCssResource(String path) throws IOException {
        InputStream is = null;
        ClassLoader cl = Theme.class.getClassLoader();
        if (cl != null) {
            is = cl.getResourceAsStream(path);
        }
        if (is == null) {
            // Fallback to the thread context classloader in case the class's own classloader
            // doesn't have visibility or is null (bootstrap-loaded classes).
            ClassLoader tccl = Thread.currentThread().getContextClassLoader();
            if (tccl != null) {
                is = tccl.getResourceAsStream(path);
            }
        }
        if (is == null) {
            throw new IOException("Theme CSS resource not found on classpath: " + path);
        }
        try (InputStream in = is) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static boolean tryLoadPersistedMode(ThemeMode[] result) {
        try {
            ThemeMode.parse(TuiUserConfig.read(PROP_KEY)).ifPresent(parsed -> result[0] = parsed);
            return true;
        } catch (RuntimeException ex) {
            logPersistedReadFallbackOnce(ex);
            return false;
        }
    }

    private static void persist(ThemeMode newMode) {
        try {
            TuiUserConfig.write(PROP_KEY, newMode.id());
        } catch (RuntimeException ex) {
            logPersistedWriteFallbackOnce(ex);
        }
    }

    private static void logStylesheetFallbackOnce(Throwable t) {
        if (!stylesheetFallbackLogged) {
            stylesheetFallbackLogged = true;
            LOG.warn("Camel TUI theme stylesheet unavailable; using built-in palette", t);
        }
    }

    private static void logTokenFallbackOnce(Throwable t) {
        if (!tokenFallbackLogged) {
            tokenFallbackLogged = true;
            LOG.warn("Camel TUI theme token resolution failed; using built-in fallback color", t);
        }
    }

    private static void logPersistedReadFallbackOnce(Throwable t) {
        if (!persistedReadFallbackLogged) {
            persistedReadFallbackLogged = true;
            LOG.warn("Camel TUI theme preference could not be read; falling back to the default theme for this session");
        }
    }

    private static void logPersistedWriteFallbackOnce(Throwable t) {
        if (!persistedWriteFallbackLogged) {
            persistedWriteFallbackLogged = true;
            LOG.warn("Camel TUI theme preference could not be saved; the selected theme may not persist across restarts",
                    t);
        }
    }

    private static void validateTokens(StyleEngine e, String stylesheet) {
        List<String> missing = new ArrayList<>();
        for (String token : REQUIRED_TOKENS) {
            try {
                Style resolved = e.resolve(new Token(token)).toStyle();
                if (resolved.equals(Style.EMPTY)) {
                    missing.add(token);
                }
            } catch (RuntimeException ex) {
                missing.add(token);
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Theme stylesheet '" + stylesheet + "' is missing required CSS tokens: " + missing);
        }
    }

    /** The panel theme: its stylesheet's engine (null when it failed to load) and the tokens resolved so far. */
    private static final class Palette {

        private final ThemeMode mode;
        private final StyleEngine engine;
        private final Map<String, Style> styles = new HashMap<>();
        private final Map<String, Color> colors = new HashMap<>();

        private Palette(ThemeMode mode, StyleEngine engine) {
            this.mode = mode;
            this.engine = engine;
        }
    }

    /** Minimal synthetic {@link Styleable}: an id-only token used for engine resolution. */
    private record Token(String id) implements Styleable {

        @Override
        public Optional<String> cssId() {
            return Optional.of(id);
        }

        @Override
        public Set<String> cssClasses() {
            return Collections.emptySet();
        }

        @Override
        public Optional<Styleable> cssParent() {
            return Optional.empty();
        }
    }
}
