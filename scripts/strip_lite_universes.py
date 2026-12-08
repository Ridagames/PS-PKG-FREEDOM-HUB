#!/usr/bin/env python3
"""Generate a genuinely classic-only MainActivity for the Lite APK."""

from pathlib import Path
import re
import sys

if len(sys.argv) != 3:
    raise SystemExit("usage: strip_lite_universes.py <full-source> <lite-output>")

source = Path(sys.argv[1]).read_text(encoding="utf-8")
output_path = Path(sys.argv[2])


def block_end(text: str, opening: int) -> int:
    depth = 0
    i = opening
    state = "code"
    while i < len(text):
        if state == "code":
            if text.startswith("//", i):
                state = "line"
                i += 2
                continue
            if text.startswith("/*", i):
                state = "comment"
                i += 2
                continue
            if text.startswith('"""', i):
                state = "triple"
                i += 3
                continue
            ch = text[i]
            if ch == '"':
                state = "string"
            elif ch == "'":
                state = "char"
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return i
        elif state == "line":
            if text[i] == "\n":
                state = "code"
        elif state == "comment":
            if text.startswith("*/", i):
                state = "code"
                i += 2
                continue
        elif state == "triple":
            if text.startswith('"""', i):
                state = "code"
                i += 3
                continue
        elif state == "string":
            if text[i] == "\\":
                i += 2
                continue
            if text[i] == '"':
                state = "code"
        elif state == "char":
            if text[i] == "\\":
                i += 2
                continue
            if text[i] == "'":
                state = "code"
        i += 1
    raise RuntimeError("unbalanced Kotlin block")


def replace_function(text: str, name: str, replacement: str) -> str:
    pattern = re.compile(
        r"(?m)^[ \t]*(?:(?:private|public|protected|internal|override|open|final|suspend|inline|tailrec|operator|infix)\s+)*fun\s+"
        + re.escape(name)
        + r"\s*\("
    )
    match = pattern.search(text)
    if not match:
        raise RuntimeError(f"function not found: {name}")
    opening = text.find("{", match.end())
    if opening < 0:
        raise RuntimeError(f"function has no block: {name}")
    closing = block_end(text, opening)
    start = text.rfind("\n", 0, match.start()) + 1
    indent = text[start:match.start()]
    end = closing + 1
    if end < len(text) and text[end] == "\n":
        end += 1
    if replacement:
        indented = "\n".join((indent + line) if line else "" for line in replacement.splitlines())
        replacement_text = indented + "\n"
    else:
        replacement_text = ""
    return text[:start] + replacement_text + text[end:]


def remove_function(text: str, name: str) -> str:
    return replace_function(text, name, "")


def remove_class(text: str, name: str) -> str:
    pattern = re.compile(r"(?m)^[ \t]*(?:private\s+)?class\s+" + re.escape(name) + r"\s*\(")
    match = pattern.search(text)
    if not match:
        raise RuntimeError(f"class not found: {name}")
    opening = text.find("{", match.end())
    if opening < 0:
        raise RuntimeError(f"class has no block: {name}")
    closing = block_end(text, opening)
    start = text.rfind("\n", 0, match.start()) + 1
    end = closing + 1
    if end < len(text) and text[end] == "\n":
        end += 1
    return text[:start] + text[end:]


# Classic palette only: universe palettes do not enter the Lite DEX.
classic_config = '''private fun getThemeConfig(key: String): ThemeConfig {
        return ThemeConfig(
            name = "Sombre Classique",
            bg = Color.parseColor("#0F172A"),
            card = Color.parseColor("#1E293B"),
            border = "#334155",
            primaryText = Color.WHITE,
            secondaryText = Color.parseColor("#38BDF8"),
            dim = Color.parseColor("#94A3B8"),
            pressColor = "#38BDF8",
            btnPick = Pair("#0284C7", "#38BDF8"),
            btnDir = Pair("#0369A1", "#38BDF8"),
            btnRev = Pair("#334155", "#64748B"),
            btnOut = Pair("#0D9488", "#14B8A6"),
            btnGo = Pair("#16A34A", "#22C55E"),
            btnCancel = Pair("#DC2626", "#EF4444")
        )
    }'''

classic_apply = '''private fun applyTheme() {
        currentTheme = "CLASSIC"
        val cfg = getThemeConfig(currentTheme)

        rootFrameLayout.setBackgroundColor(cfg.bg)
        rootLayout.setBackgroundColor(Color.TRANSPARENT)
        mainCol.setBackgroundColor(Color.TRANSPARENT)

        titleView.setTextColor(cfg.primaryText)
        subtitleView.setTextColor(cfg.secondaryText)
        subtitleView.text = cfg.name.uppercase()

        section1Title.setTextColor(cfg.secondaryText)
        section2Title.setTextColor(cfg.secondaryText)
        section3Title.setTextColor(cfg.secondaryText)

        checkView.setTextColor(cfg.secondaryText)
        statusView.setTextColor(cfg.primaryText)
        hashView.setTextColor(cfg.secondaryText)

        verifyBox.setTextColor(cfg.dim)
        deleteBox.setTextColor(cfg.dim)
        outView.setTextColor(cfg.dim)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            bar.progressTintList = ColorStateList.valueOf(cfg.primaryText)
            bar.progressBackgroundTintList = ColorStateList.valueOf(cfg.card)
        }

        cardViews.forEach { card ->
            card.background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }

        rebuildButtons()

        val modeBtnStyleBg = GradientDrawable().apply {
            setColor(Color.parseColor(cfg.btnRev.first))
            cornerRadius = dp(6).toFloat()
            setStroke(dp(2), Color.parseColor(cfg.btnRev.second))
        }
        menuBtn.background = modeBtnStyleBg
        menuBtn.setTextColor(cfg.secondaryText)
        menuBtn.text = tr("menu_btn")
        menuBtn.setOnClickListener { showCustomMenu(menuBtn) }

        refresh()
    }'''

source = replace_function(source, "getThemeConfig", classic_config)
source = replace_function(source, "applyTheme", classic_apply)

# Remove all full-only lifecycle/media and universe methods.
for name in (
    "checkFirstRunWelcome",
    "onResume",
    "onPause",
    "onDestroy",
    "setupBackgroundMedia",
    "playClickSound",
    "triggerSuccessReward",
    "startFortniteBusAnimation",
    "stopFortniteBusAnimation",
    "scheduleNextBusRun",
    "runFortniteBus",
    "showThemeDialog",
):
    source = remove_function(source, name)

# Remove the video-view class used only by Full universe backgrounds.
source = remove_class(source, "AspectRatioVideoView")

# Remove references to methods and fields that existed only for universe effects.
for call in (
    "checkFirstRunWelcome()",
    "stopFortniteBusAnimation()",
    "startFortniteBusAnimation()",
    "triggerSuccessReward()",
):
    source = source.replace(call, "")

# Lite always starts in Classic; no theme preference is read.
source = re.sub(
    r'''(?s)        if \(BuildConfig\.FLAVOR == "lite"\) \{\s*currentTheme = "CLASSIC"\s*\} else \{\s*currentTheme = prefs\.getString\("theme", "CLASSIC"\) \?: "CLASSIC"\s*\}''',
    '        currentTheme = "CLASSIC"',
    source,
)

# Remove the Full-only theme menu option.
source = re.sub(
    r'''(?s)        if \(BuildConfig\.FLAVOR != "lite"\) \{\s*addMenuOption\(tr\("menu_universe"\)\) \{\s*dialog\.dismiss\(\)\s*showThemeDialog\(\)\s*\}\s*\}\s*''',
    "",
    source,
)

# Remove Full-only video overlay setup from the screen.
source = re.sub(
    r'''(?s)        bgVideoView = AspectRatioVideoView\(this\)\.apply \{\s*layoutParams = FrameLayout\.LayoutParams\(MATCH_PARENT, MATCH_PARENT, Gravity\.CENTER\)\s*\}\s*rootFrameLayout\.addView\(bgVideoView\)\s*.*?universeOverlayView\?\.let \{ overlay ->\s*overlay\.visibility = View\.GONE\s*rootFrameLayout\.addView\(overlay, FrameLayout\.LayoutParams\(MATCH_PARENT, MATCH_PARENT\)\)\s*\}\s*''',
    "",
    source,
)

# Remove the Fortnite Battle Bus resource and view.
source = re.sub(
    r'''(?s)        var busRes = resources\.getIdentifier\("fn_bus", "drawable", packageName\).*?        \}\s*\n\s*setContentView\(rootFrameLayout\)''',
    "        setContentView(rootFrameLayout)",
    source,
)

# Remove the optional Fortnite reward chest from the action row.
source = re.sub(
    r'''(?s)        rewardChestView = ImageView\(this\)\.apply \{\s*visibility = View\.GONE\s*scaleType = ImageView\.ScaleType\.FIT_CENTER\s*\}\s*actionRowLayout\.addView\(rewardChestView, LinearLayout\.LayoutParams\(dp\(44\), dp\(44\)\)\.apply \{ leftMargin = dp\(8\) \}\)\s*''',
    "",
    source,
)
# Remove any remaining hide/reset lines for the Full-only reward chest.
source = re.sub(r'(?m)^[ \t]*.*rewardChestView.*\n', "", source)

# Replace the subtitle with the Classic theme label.
source = source.replace('text = tr("universe")', 'text = "SOMBRE CLASSIQUE"')

# Remove universe-only translations and diagnostics.
source = re.sub(
    r'(?m)^[ \t]*"(?:universe|menu_universe|dialog_universe_title|bus_pop)" to mapOf\([^\n]*\n',
    "",
    source,
)
source = re.sub(r'(?m)^[ \t]*appendLine\("Univers : \$currentTheme"\)\s*\n', "", source)

# No universe-specific click sounds in Lite.
source = source.replace('            if (currentTheme == "GOW") playClickSound("gow_click")\n', "")
source = source.replace('            else if (currentTheme == "FORTNITE") playClickSound("fn_click")\n', "")

# Remove Full-only fields and their imports.
for line in (
    "    private var bgVideoView: AspectRatioVideoView? = null\n",
    "    private var universeOverlayView: View? = null\n",
    "    private var musicPlayer: MediaPlayer? = null\n",
    "    private var clickPlayer: MediaPlayer? = null\n",
    "    private var fnBusPlayer: MediaPlayer? = null\n",
    "    private var busImageView: ImageView? = null\n",
    "    private var rewardChestView: ImageView? = null\n",
    "    private val busHandler = Handler(Looper.getMainLooper())\n",
    "    private val random = Random()\n",
    "import android.media.MediaPlayer\n",
    "import android.widget.VideoView\n",
    "import java.util.Random\n",
):
    source = source.replace(line, "")

# Remove any leftover Full-only references in the generated source.
for token in (
    "FORTNITE", "GOW", "TLOU", "GENSHIN", "CYBERPUNK", "GTA6",
    "Fortnite", "God of War", "The Last of Us", "Genshin Impact",
    "Cyberpunk", "GTA V", "GTA VI", "universe", "Universe",
    "fn_", "gow_", "bus_sound", "fnBus", "busImage",
    "rewardChest", "chest_open_fn", "createUniverseOverlay",
    "AspectRatioVideoView", "bgVideoView", "musicPlayer",
    "clickPlayer", "busHandler", "scheduleNextBusRun",
):
    if token in source:
        raise SystemExit(f"Lite source still contains Full-only token: {token}")

output_path.parent.mkdir(parents=True, exist_ok=True)
output_path.write_text(source, encoding="utf-8")
print(f"Lite MainActivity generated: {output_path} ({len(source)} chars)")
