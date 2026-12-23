package com.zealgains;

import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.input.KeyListener;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseListener;
import net.runelite.client.input.MouseWheelListener;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

import javax.inject.Inject;
import javax.inject.Singleton;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The "ZG Rules" window: drawn inside the game screen, opened from the Zealgains overlay's right-click menu or the
 * side panel button. Styled like the rules post on Discord (dark theme, bold/underline, bullets, numbered steps).
 *
 * Title bar: drag to move, X to close. Toolbar: search box (click to type; Enter / ▲▼ step through matches, Esc or
 * a click elsewhere stops typing) and zoom (A− / A+, click the % to reset, or Ctrl + mouse wheel). Tabs jump to a
 * section. Bottom-right corner resizes. Mouse input inside the window, and keys while typing in the search box, are
 * kept from the game; everything else plays as normal. Position, size and zoom are saved.
 */
@Singleton
class ZealgainsRulesWindow extends Overlay
{
	// ── Settings keys ──

	private static final String CONFIG_GROUP = "zealgains";
	private static final String BOUNDS_KEY = "rulesWindowBounds";
	private static final String ZOOM_KEY = "rulesWindowZoom";
	private static final String LANGUAGE_KEY = "rulesLanguage"; // ZealgainsConfig.rulesLanguage()

	// ── Window chrome (fixed size, not zoomed) ──

	private static final int DEFAULT_W = 600;
	private static final int DEFAULT_H = 500;
	private static final int MIN_W = 460;
	private static final int MIN_H = 260;
	private static final int ARC = 10;
	private static final int PAD = 16;
	private static final int TITLE_H = 36;
	private static final int CTRL_H = 28;        // toolbar controls
	private static final int TAB_H = 26;
	private static final int CLOSE_SIZE = 24;
	private static final int BTN_W = 28;
	private static final int ZOOM_LABEL_W = 46;
	private static final int COUNTER_W = 46;
	private static final int LANG_W = 50;
	private static final int MENU_W = 130;
	private static final int MENU_ITEM_H = 26;
	private static final int GRIP = 16;
	private static final int SCROLLBAR_W = 6;
	private static final int SCROLLBAR_GAP = 10;
	private static final int MIN_THUMB = 24;
	private static final int SCROLL_STEP = 40;
	private static final int MAX_QUERY = 40;

	// ── Content sizes, multiplied by the zoom and TEXT_SCALE ──

	private static final int[] ZOOMS = {80, 90, 100, 110, 125, 140, 160, 180, 200};
	private static final int DEFAULT_ZOOM = 2; // index of 100
	// 100% draws the text at 80% of the sizes below (the old 100% looked too big on a normal screen);
	// 200% equals the old 160%
	private static final float TEXT_SCALE = 0.8f;
	private static final int BODY_SIZE = 14;
	private static final int HEADER_SIZE = 17;
	private static final int BULLET_INDENT = 20;
	private static final int SUB_INDENT = 40;
	private static final int NUMBER_INDENT = 28;  // room for "10."
	private static final int BOX_PAD = 12;
	private static final int GAP = 9;
	private static final int MAX_COLUMN = 640;   // ~85 characters: longer lines are hard to follow

	// ── Colours (Discord dark theme) ──

	private static final Color BG = new Color(49, 51, 56, 248);
	private static final Color TITLE_BG = new Color(43, 45, 49, 252);
	private static final Color BORDER = new Color(63, 65, 71);
	private static final Color SHADOW = new Color(0, 0, 0, 100);
	private static final Color TEXT = new Color(219, 222, 225);
	private static final Color HEADER = new Color(242, 243, 245);
	private static final Color MUTED = new Color(148, 155, 164);
	private static final Color DIVIDER = new Color(78, 80, 88);
	private static final Color BOX_BG = new Color(43, 45, 49);
	private static final Color BOX_BAR = new Color(241, 196, 15);         // Key Times box ("> ")
	private static final Color ZERO_BOX_BAR = new Color(237, 66, 69);     // Zero Tolerance box ("!> ")
	private static final Color DETAIL = new Color(176, 181, 189);         // "  | " detail lines under a rule
	private static final Color TEAM_RED = new Color(240, 110, 105);       // {red}
	private static final Color TEAM_BLUE = new Color(95, 160, 255);       // {blue}
	private static final Color WARN = new Color(250, 85, 85);             // {warn}: bans, kicks, consequences
	private static final Color YELLOW = new Color(254, 231, 92);          // {yellow}: must-not-miss reminders
	private static final Color TIME = new Color(242, 196, 110);   // 12:45, 5:00, 4:45, 12:00...
	private static final Color INPUT_BG = new Color(30, 31, 34);
	private static final Color FOCUS = new Color(88, 101, 242);
	private static final Color NO_MATCH = new Color(242, 63, 67);
	private static final Color MATCH_BG = new Color(250, 168, 26, 80);
	private static final Color CURRENT_MATCH_BG = new Color(250, 168, 26, 200);
	private static final Color BUTTON_BG = new Color(64, 66, 73);
	private static final Color BUTTON_HOVER_BG = new Color(78, 80, 88);
	private static final Color CLOSE_HOVER_BG = new Color(218, 55, 60);
	private static final Color TAB_HOVER_BG = new Color(55, 57, 63);
	private static final Color TAB_ACTIVE_BG = new Color(78, 80, 88);
	private static final Color TRACK = new Color(43, 45, 49);
	private static final Color THUMB = new Color(26, 27, 30);
	private static final Color GRIP_COLOR = new Color(255, 255, 255, 70);

	private static final Font TITLE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 15);
	private static final Font UI_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
	private static final Font UI_BOLD = new Font(Font.SANS_SERIF, Font.BOLD, 12);

	// ── Parsed rules ──

	private enum Kind
	{
		HEADER,
		TEXT,
		BULLET,
		SUB_BULLET,
		NUMBERED,
		DETAIL,    // "  | " softer text lined up under the rule/bullet above it, no marker
		DIVIDER,
		GAP,
		ANCHOR
	}

	// Box styles: none, the gold Key Times box ("> "), the red Zero Tolerance box ("!> ")
	private static final int NO_BOX = 0;
	private static final int KEY_BOX = 1;
	private static final int ZERO_BOX = 2;

	private static final class Run
	{
		final String text;
		final boolean bold;
		final boolean italic;
		final boolean underline;
		final Color tint; // {red} / {blue} / {warn}; null = the paragraph's colour

		Run(String text, boolean bold, boolean italic, boolean underline, Color tint)
		{
			this.text = text;
			this.bold = bold;
			this.italic = italic;
			this.underline = underline;
			this.tint = tint;
		}
	}

	private static final class Para
	{
		final Kind kind;
		final int box;         // NO_BOX, KEY_BOX or ZERO_BOX
		final boolean boxed;
		final String label;    // NUMBERED: "1."; ANCHOR: the tab name
		final List<Run> runs;
		final String plain;    // the text as drawn, lower case, for search
		Kind parent;           // DETAIL: the kind of item it sits under, for its indent

		Para(Kind kind, int box, String label, List<Run> runs)
		{
			this.kind = kind;
			this.box = box;
			this.boxed = box != NO_BOX;
			this.label = label;
			this.runs = runs;
			StringBuilder sb = new StringBuilder();
			if (runs != null)
			{
				for (Run r : runs)
				{
					sb.append(r.text);
				}
			}
			this.plain = fold(sb.toString());
		}
	}

	private static final Map<ZealgainsConfig.RulesLanguage, List<Para>> PARAS = new EnumMap<>(ZealgainsConfig.RulesLanguage.class);

	static
	{
		for (ZealgainsConfig.RulesLanguage lang : ZealgainsConfig.RulesLanguage.values())
		{
			PARAS.put(lang, parse(ZealgainsRulesText.rulesText(lang)));
		}
	}

	// Lower case with accents removed, one char out for each char in, so offsets still line up with the text
	// ("Preparación" is found by "preparacion")
	private static String fold(String s)
	{
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++)
		{
			char c = s.charAt(i);
			if (c == '\u00A0')
			{
				sb.append(' ');
				continue;
			}
			String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
			sb.append(Character.toLowerCase(d.isEmpty() ? c : d.charAt(0)));
		}
		return sb.toString();
	}

	private static List<Para> parse(String[] lines)
	{
		List<Para> out = new ArrayList<>();
		Kind lastItem = Kind.TEXT; // the last bullet/sub-bullet/numbered item, for DETAIL indents
		for (String raw : lines)
		{
			String line = raw.replaceAll("\\s+$", "");
			int box = NO_BOX;
			if (line.startsWith("!> ") || line.equals("!>"))
			{
				box = ZERO_BOX;
				line = line.length() > 3 ? line.substring(3) : "";
			}
			else if (line.startsWith("> ") || line.equals(">"))
			{
				box = KEY_BOX;
				line = line.length() > 2 ? line.substring(2) : "";
			}
			String trimmed = line.trim();
			Para p;
			if (trimmed.isEmpty())
			{
				p = new Para(Kind.GAP, box, null, null);
			}
			else if (trimmed.startsWith("@tab "))
			{
				p = new Para(Kind.ANCHOR, NO_BOX, trimmed.substring(5).trim(), null);
			}
			else if (trimmed.equals("---"))
			{
				p = new Para(Kind.DIVIDER, box, null, null);
			}
			else if (trimmed.startsWith("### "))
			{
				p = new Para(Kind.HEADER, box, null, parseInline(trimmed.substring(4)));
			}
			else if (line.startsWith("  | "))
			{
				p = new Para(Kind.DETAIL, box, null, parseInline(line.substring(4)));
				p.parent = lastItem;
			}
			else if (line.startsWith("  - "))
			{
				p = new Para(Kind.SUB_BULLET, box, null, parseInline(line.substring(4)));
			}
			else if (trimmed.startsWith("- "))
			{
				p = new Para(Kind.BULLET, box, null, parseInline(trimmed.substring(2)));
			}
			else if (trimmed.matches("^\\d+\\. .*"))
			{
				int dot = trimmed.indexOf(". ");
				p = new Para(Kind.NUMBERED, box, trimmed.substring(0, dot + 1), parseInline(trimmed.substring(dot + 2)));
			}
			else
			{
				p = new Para(Kind.TEXT, box, null, parseInline(trimmed));
			}
			if (p.kind == Kind.BULLET || p.kind == Kind.SUB_BULLET || p.kind == Kind.NUMBERED || p.kind == Kind.TEXT
				|| p.kind == Kind.HEADER)
			{
				lastItem = p.kind;
			}
			out.add(p);
		}
		return out;
	}

	// **bold**, __underline__ and *italic* toggle on and off; {red} / {blue} / {warn} / {yellow} colour the text until {/}
	private static List<Run> parseInline(String s)
	{
		List<Run> runs = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		boolean bold = false;
		boolean italic = false;
		boolean underline = false;
		Color tint = null;
		int i = 0;
		while (i < s.length())
		{
			Color newTint = s.startsWith("{red}", i) ? TEAM_RED
				: s.startsWith("{blue}", i) ? TEAM_BLUE
				: s.startsWith("{warn}", i) ? WARN
				: s.startsWith("{yellow}", i) ? YELLOW
				: null;
			if (newTint != null || s.startsWith("{/}", i))
			{
				flush(runs, cur, bold, italic, underline, tint);
				tint = newTint;
				i = s.indexOf('}', i) + 1;
			}
			else if (s.startsWith("**", i))
			{
				flush(runs, cur, bold, italic, underline, tint);
				bold = !bold;
				i += 2;
			}
			else if (s.startsWith("__", i))
			{
				flush(runs, cur, bold, italic, underline, tint);
				underline = !underline;
				i += 2;
			}
			else if (s.charAt(i) == '*')
			{
				flush(runs, cur, bold, italic, underline, tint);
				italic = !italic;
				i++;
			}
			else
			{
				cur.append(s.charAt(i));
				i++;
			}
		}
		flush(runs, cur, bold, italic, underline, tint);
		return runs;
	}

	private static void flush(List<Run> runs, StringBuilder cur, boolean bold, boolean italic, boolean underline, Color tint)
	{
		if (cur.length() > 0)
		{
			runs.add(new Run(cur.toString(), bold, italic, underline, tint));
			cur.setLength(0);
		}
	}

	private static final Map<Integer, Font> FONTS = new HashMap<>();

	// Game-clock times in the text are drawn in a soft gold so they're easy to spot
	private static final Pattern TIME_PATTERN = Pattern.compile("\\d{1,2}:\\d{2}");

	private static Font font(int size, boolean bold, boolean italic)
	{
		int style = (bold ? Font.BOLD : 0) | (italic ? Font.ITALIC : 0);
		return FONTS.computeIfAbsent(size * 4 + style, k -> new Font(Font.SANS_SERIF, style, size));
	}

	// A word: one or more runs with no space between them, so it never wraps in the middle
	private static final class Piece
	{
		final String text;
		final Run style;
		final int start; // offset in the paragraph's text

		Piece(String text, Run style, int start)
		{
			this.text = text;
			this.style = style;
			this.start = start;
		}
	}

	private static final class Word
	{
		final List<Piece> pieces = new ArrayList<>();
		Run spaceBefore; // style of the space before this word; null for the first word
		int spaceAt;
	}

	private static List<Word> words(List<Run> runs)
	{
		List<Word> out = new ArrayList<>();
		Word cur = new Word();
		Run pendingSpace = null;
		int pendingSpaceAt = -1;
		int off = 0;
		for (Run r : runs)
		{
			String t = r.text;
			int i = 0;
			while (i < t.length())
			{
				if (t.charAt(i) == ' ')
				{
					if (pendingSpace == null)
					{
						pendingSpace = r;
						pendingSpaceAt = off + i;
					}
					i++;
					continue;
				}
				int end = t.indexOf(' ', i);
				if (end < 0)
				{
					end = t.length();
				}
				if (pendingSpace != null && !cur.pieces.isEmpty())
				{
					out.add(cur);
					cur = new Word();
					cur.spaceBefore = pendingSpace;
					cur.spaceAt = pendingSpaceAt;
				}
				pendingSpace = null;
				cur.pieces.add(new Piece(t.substring(i, end), r, off + i));
				i = end;
			}
			off += t.length();
		}
		if (!cur.pieces.isEmpty())
		{
			out.add(cur);
		}
		return out;
	}

	// ── Laid-out drawing operations (x from the column's left edge, y from the top of the content) ──

	private enum OpType
	{
		TEXT,      // a word piece
		SPACE,     // a space between words: not drawn, but highlighted when a search match spans it
		UNDERLINE,
		DOT,
		RING,
		RULE,
		BOX
	}

	private static final class Op
	{
		final OpType type;
		final String text;
		final Font font;
		final Color color;
		final int x;
		final int y;      // TEXT/SPACE: baseline; DOT/RING: centre; others: top
		final int w;
		final int h;
		final int para;   // TEXT/SPACE: index into PARAS
		final int start;  // TEXT/SPACE: offset in the paragraph's text

		Op(OpType type, String text, Font font, Color color, int x, int y, int w, int h, int para, int start)
		{
			this.type = type;
			this.text = text;
			this.font = font;
			this.color = color;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.para = para;
			this.start = start;
		}
	}

	private static final class Anchor
	{
		final String name;
		final int y;

		Anchor(String name, int y)
		{
			this.name = name;
			this.y = y;
		}
	}

	private static final class Match
	{
		final int para;
		final int start;
		final int end;
		final int index;
		int y;

		Match(int para, int start, int end, int index)
		{
			this.para = para;
			this.start = start;
			this.end = end;
			this.index = index;
		}
	}

	private enum Drag
	{
		NONE,
		MOVE,
		RESIZE,
		SCROLLBAR
	}

	private final Client client;
	private final ConfigManager configManager;
	private final ZealgainsConfig config;

	// All state below is guarded by `this`: render() runs on the client thread, mouse/key events on the Swing thread
	private boolean visible;
	private boolean loaded;
	private final Rectangle bounds = new Rectangle();
	private int zoomIndex = DEFAULT_ZOOM;
	private int scroll;
	private double pendingScrollRatio = -1; // keeps the reading position across a zoom change
	private Point hover;
	private ZealgainsConfig.RulesLanguage language = ZealgainsConfig.RulesLanguage.ENGLISH;
	private List<Para> paras = PARAS.get(ZealgainsConfig.RulesLanguage.ENGLISH);
	private boolean languageMenuOpen;

	// Layout
	private List<Op> ops = new ArrayList<>();
	private List<Anchor> anchors = new ArrayList<>();
	private int contentHeight;
	private int laidOutWidth = -1;
	private int laidOutZoom = -1;
	private ZealgainsConfig.RulesLanguage laidOutLanguage;

	// Search
	private final StringBuilder query = new StringBuilder();
	private boolean searchFocused;
	private boolean matchesDirty = true;
	private boolean scrollToMatch;
	private List<Match> matches = new ArrayList<>();
	private final Map<Integer, List<Match>> matchesByPara = new HashMap<>();
	private int currentMatch;

	// Tab rectangles from the last frame (sized to their labels), used for clicks
	private final List<Rectangle> tabRects = new ArrayList<>();
	private Font tabFont = UI_BOLD;

	// Tabs: the tab last clicked stays highlighted while the scroll position is still where it put it
	private int clickedTab = -1;
	private int clickedTabScroll = -1;

	private Drag drag = Drag.NONE;
	private Point dragStart;
	private Rectangle dragStartBounds;
	private int dragStartScroll;
	private boolean pressInside; // a press inside the window: its release/drag are kept from the game too

	@Inject
	ZealgainsRulesWindow(Client client, ConfigManager configManager, ZealgainsConfig config)
	{
		this.client = client;
		this.configManager = configManager;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ALWAYS_ON_TOP);
		setPriority(Overlay.PRIORITY_HIGHEST);
		setMovable(false);
		setResizable(false);
		setSnappable(false);
		setDragTargetable(false);
	}

	// Reopens where it was left: same scroll position, tab and search text (for this session)
	synchronized void open()
	{
		visible = true;
	}

	synchronized void close()
	{
		visible = false;
		drag = Drag.NONE;
		searchFocused = false;
		languageMenuOpen = false;
		hover = null;
	}

	// Open and actually on screen: the window is only drawn in game, so it must not catch clicks or keys on the
	// login screen (it can be opened from the settings there)
	private boolean shown()
	{
		GameState state = client.getGameState();
		return visible && (state == GameState.LOGGED_IN || state == GameState.LOADING || state == GameState.HOPPING);
	}

	private float zoom()
	{
		return ZOOMS[zoomIndex] / 100f * TEXT_SCALE;
	}

	private int z(int v)
	{
		return Math.round(v * zoom());
	}

	// ── Drawing ──

	@Override
	public Dimension render(Graphics2D graphics)
	{
		synchronized (this)
		{
			if (!visible)
			{
				return null;
			}

			if (!loaded)
			{
				loadSettings();
			}
			clampBounds();

			Graphics2D g = (Graphics2D) graphics.create();
			try
			{
				draw(g);
			}
			finally
			{
				g.dispose();
			}
		}
		return null;
	}

	private void draw(Graphics2D g)
	{
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

		// Language (setting or the window's own language button); switching starts the new text from the top
		ZealgainsConfig.RulesLanguage lang = config != null ? config.rulesLanguage() : language;
		if (lang == null)
		{
			lang = ZealgainsConfig.RulesLanguage.ENGLISH;
		}
		if (lang != language)
		{
			language = lang;
			scroll = 0;
			clickedTab = -1;
		}
		paras = PARAS.get(language);
		float opacity = config != null ? clamp(config.rulesOpacity(), 30, 100) / 100f : 1f;
		String title = ZealgainsRulesText.title(language);

		int x = bounds.x;
		int y = bounds.y;
		int w = bounds.width;
		int h = bounds.height;

		// Frame (the Opacity setting fades the backgrounds; text and buttons stay solid)
		g.setColor(fade(SHADOW, opacity));
		g.fillRoundRect(x + 3, y + 4, w, h, ARC, ARC);
		g.setColor(fade(BG, opacity));
		g.fillRoundRect(x, y, w, h, ARC, ARC);

		// Title bar (top corners rounded, bottom edge square)
		g.setColor(fade(TITLE_BG, opacity));
		g.fillRoundRect(x, y, w, TITLE_H, ARC, ARC);
		g.fillRect(x, y + TITLE_H - ARC, w, ARC);
		g.setColor(BORDER);
		g.drawLine(x, y + TITLE_H, x + w - 1, y + TITLE_H);

		// Drag handle dots, top centre
		g.setColor(GRIP_COLOR);
		for (int i = -3; i <= 3; i++)
		{
			g.fillRect(x + w / 2 + i * 5, y + 4, 2, 2);
		}

		// Close button
		Rectangle cb = closeBounds();
		g.setColor(isHover(cb) ? CLOSE_HOVER_BG : BUTTON_BG);
		g.fillRoundRect(cb.x, cb.y, cb.width, cb.height, 6, 6);
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		int m = 7;
		g.drawLine(cb.x + m, cb.y + m, cb.x + cb.width - m, cb.y + cb.height - m);
		g.drawLine(cb.x + cb.width - m, cb.y + m, cb.x + m, cb.y + cb.height - m);
		g.setStroke(new BasicStroke(1f));

		// Title, centred (nudged left if it would run into the close button)
		g.setFont(TITLE_FONT);
		g.setColor(HEADER);
		FontMetrics tfm = g.getFontMetrics();
		int tw = tfm.stringWidth(title);
		int tx = Math.max(x + PAD, Math.min(x + (w - tw) / 2, cb.x - 8 - tw));
		g.drawString(title, tx, y + (TITLE_H + tfm.getAscent() - tfm.getDescent()) / 2 + 1);

		// Content layout first: the toolbar and tabs need the matches and section positions
		Rectangle view = viewBounds();
		int textArea = view.width - SCROLLBAR_W - SCROLLBAR_GAP;
		int column = Math.min(textArea, z(MAX_COLUMN));
		int colX = view.x + Math.max(0, (textArea - column) / 2);
		layout(g, column);
		if (matchesDirty)
		{
			findMatches();
		}
		if (pendingScrollRatio >= 0)
		{
			scroll = (int) Math.round(pendingScrollRatio * contentHeight);
			pendingScrollRatio = -1;
		}
		if (scrollToMatch && !matches.isEmpty())
		{
			scroll = matches.get(currentMatch).y - view.height / 3;
		}
		scrollToMatch = false;
		scroll = clamp(scroll, 0, maxScroll(view));

		drawToolbar(g);
		drawTabs(g, view);

		// Content
		Shape oldClip = g.getClip();
		g.clipRect(view.x, view.y, view.width, view.height);
		int top = view.y - scroll;

		// Pass 1: Key Times box backgrounds
		for (Op op : ops)
		{
			if (op.type == OpType.BOX && onScreen(top + op.y, op.h, view))
			{
				int bx = colX + op.x;
				int by = top + op.y;
				g.setColor(op.color);
				g.fillRoundRect(bx, by, 10, op.h, 8, 8);
				g.setColor(fade(BOX_BG, opacity));
				g.fillRoundRect(bx + 4, by, op.w - 4, op.h, 8, 8);
				g.fillRect(bx + 4, by, 6, op.h);
			}
		}

		// Pass 2: search highlights
		if (!matchesByPara.isEmpty())
		{
			for (Op op : ops)
			{
				if (op.type != OpType.TEXT && op.type != OpType.SPACE)
				{
					continue;
				}
				List<Match> list = matchesByPara.get(op.para);
				if (list == null || !onScreen(top + op.y - op.font.getSize(), op.font.getSize() * 2, view))
				{
					continue;
				}
				FontMetrics fm = g.getFontMetrics(op.font);
				int end = op.start + op.text.length();
				for (Match mt : list)
				{
					int hs = Math.max(mt.start, op.start);
					int he = Math.min(mt.end, end);
					if (hs >= he)
					{
						continue;
					}
					int x0 = colX + op.x + fm.stringWidth(op.text.substring(0, hs - op.start));
					int x1 = colX + op.x + fm.stringWidth(op.text.substring(0, he - op.start));
					g.setColor(mt.index == currentMatch ? CURRENT_MATCH_BG : MATCH_BG);
					g.fillRect(x0, top + op.y - fm.getAscent(), x1 - x0, fm.getAscent() + fm.getDescent());
				}
			}
		}

		// Pass 3: text and markers
		for (Op op : ops)
		{
			int oy = top + op.y;
			int ox = colX + op.x;
			switch (op.type)
			{
				case TEXT:
					if (onScreen(oy - op.font.getSize(), op.font.getSize() * 2, view))
					{
						g.setFont(op.font);
						g.setColor(op.color);
						g.drawString(op.text, ox, oy);
					}
					break;
				case UNDERLINE:
					if (onScreen(oy, 1, view))
					{
						g.setColor(op.color);
						g.fillRect(ox, oy, op.w, Math.max(1, op.h));
					}
					break;
				case DOT:
				case RING:
					if (onScreen(oy - op.w, op.w * 2, view))
					{
						int r = op.w / 2;
						g.setColor(op.color);
						if (op.type == OpType.DOT)
						{
							g.fillOval(ox - r, oy - r, op.w, op.w);
						}
						else
						{
							g.drawOval(ox - r, oy - r, op.w, op.w);
						}
					}
					break;
				case RULE:
					if (onScreen(oy, 4, view))
					{
						g.setColor(op.color);
						g.drawLine(ox, oy, ox + op.w, oy);
						g.drawLine(ox, oy + 3, ox + op.w, oy + 3);
					}
					break;
				default:
					break;
			}
		}
		g.setClip(oldClip);

		// Scrollbar, only when the rules don't fit
		Rectangle thumb = thumbBounds(view);
		if (thumb != null)
		{
			Rectangle track = trackBounds(view);
			g.setColor(TRACK);
			g.fillRoundRect(track.x, track.y, track.width, track.height, SCROLLBAR_W, SCROLLBAR_W);
			g.setColor(THUMB);
			g.fillRoundRect(thumb.x, thumb.y, thumb.width, thumb.height, SCROLLBAR_W, SCROLLBAR_W);
		}

		// Resize grip, bottom-right corner
		g.setColor(GRIP_COLOR);
		int gx = x + w - 4;
		int gy = y + h - 4;
		for (int i = 1; i <= 3; i++)
		{
			g.drawLine(gx - i * 4, gy, gx, gy - i * 4);
		}

		if (languageMenuOpen)
		{
			drawLanguageMenu(g);
		}

		g.setColor(BORDER);
		g.drawRoundRect(x, y, w - 1, h - 1, ARC, ARC);
	}

	private static Color fade(Color c, float opacity)
	{
		if (opacity >= 1f)
		{
			return c;
		}
		return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.round(c.getAlpha() * opacity));
	}

	private static boolean onScreen(int top, int height, Rectangle view)
	{
		return top + height >= view.y && top <= view.y + view.height;
	}

	private boolean isHover(Rectangle r)
	{
		return hover != null && r.contains(hover);
	}

	private void drawToolbar(Graphics2D g)
	{
		// Search box
		Rectangle sb = searchBounds();
		g.setColor(INPUT_BG);
		g.fillRoundRect(sb.x, sb.y, sb.width, sb.height, 8, 8);
		if (searchFocused)
		{
			g.setColor(FOCUS);
			g.drawRoundRect(sb.x, sb.y, sb.width - 1, sb.height - 1, 8, 8);
		}

		// Magnifying glass
		int mx = sb.x + 12;
		int my = sb.y + sb.height / 2;
		g.setColor(MUTED);
		g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.drawOval(mx - 5, my - 6, 9, 9);
		g.drawLine(mx + 3, my + 2, mx + 6, my + 5);

		boolean hasQuery = query.length() > 0;
		Rectangle clear = searchClearBounds();
		if (hasQuery)
		{
			g.setColor(isHover(clear) ? HEADER : MUTED);
			int cx = clear.x + clear.width / 2;
			int cy = clear.y + clear.height / 2;
			g.drawLine(cx - 4, cy - 4, cx + 4, cy + 4);
			g.drawLine(cx + 4, cy - 4, cx - 4, cy + 4);
		}
		g.setStroke(new BasicStroke(1f));

		int textLeft = sb.x + 24;
		int textRight = hasQuery ? clear.x - 4 : sb.x + sb.width - 8;
		g.setFont(UI_FONT);
		FontMetrics fm = g.getFontMetrics();
		int baseline = sb.y + (sb.height + fm.getAscent() - fm.getDescent()) / 2;
		Shape oldClip = g.getClip();
		g.clipRect(textLeft, sb.y, Math.max(0, textRight - textLeft), sb.height);
		if (!hasQuery && !searchFocused)
		{
			g.setColor(MUTED);
			g.drawString(ZealgainsRulesText.searchHint(language), textLeft, baseline);
		}
		else
		{
			String q = query.toString();
			int qw = fm.stringWidth(q);
			int qx = Math.min(textLeft, textRight - 2 - qw); // long queries keep their end in view
			g.setColor(HEADER);
			g.drawString(q, qx, baseline);
			if (searchFocused && (System.currentTimeMillis() / 530) % 2 == 0)
			{
				g.fillRect(qx + qw + 1, baseline - fm.getAscent() + 1, 1, fm.getAscent() + fm.getDescent() - 2);
			}
		}
		g.setClip(oldClip);

		// Match counter + previous/next
		Rectangle counter = counterBounds();
		if (hasQuery)
		{
			String c = matches.isEmpty() ? "0/0" : (currentMatch + 1) + "/" + matches.size();
			g.setFont(UI_FONT);
			g.setColor(matches.isEmpty() ? NO_MATCH : MUTED);
			drawCentered(g, c, counter);
		}
		boolean canStep = !matches.isEmpty();
		drawButton(g, prevBounds(), canStep);
		drawButton(g, nextBounds(), canStep);
		g.setColor(canStep ? HEADER : MUTED);
		triangle(g, prevBounds(), true);
		triangle(g, nextBounds(), false);

		// Language button: code + small down arrow
		Rectangle lb = languageBounds();
		g.setColor(languageMenuOpen || isHover(lb) ? BUTTON_HOVER_BG : BUTTON_BG);
		g.fillRoundRect(lb.x, lb.y, lb.width, lb.height, 6, 6);
		g.setFont(UI_BOLD);
		g.setColor(HEADER);
		FontMetrics lfm = g.getFontMetrics();
		String code = language.getCode();
		int codeX = lb.x + (lb.width - lfm.stringWidth(code) - 12) / 2;
		g.drawString(code, codeX, lb.y + (lb.height + lfm.getAscent() - lfm.getDescent()) / 2);
		int ax = codeX + lfm.stringWidth(code) + 8;
		int ay = lb.y + lb.height / 2;
		g.fillPolygon(new int[]{ax - 4, ax + 4, ax}, new int[]{ay - 2, ay - 2, ay + 3}, 3);

		// Zoom
		Rectangle out = zoomOutBounds();
		Rectangle in = zoomInBounds();
		Rectangle label = zoomLabelBounds();
		drawButton(g, out, zoomIndex > 0);
		drawButton(g, in, zoomIndex < ZOOMS.length - 1);
		g.setFont(UI_BOLD);
		g.setColor(zoomIndex > 0 ? HEADER : MUTED);
		drawCentered(g, "A−", out);
		g.setColor(zoomIndex < ZOOMS.length - 1 ? HEADER : MUTED);
		drawCentered(g, "A+", in);
		g.setFont(UI_FONT);
		g.setColor(isHover(label) && zoomIndex != DEFAULT_ZOOM ? HEADER : MUTED);
		drawCentered(g, ZOOMS[zoomIndex] + "%", label);
	}

	private void drawButton(Graphics2D g, Rectangle r, boolean enabled)
	{
		g.setColor(enabled && isHover(r) ? BUTTON_HOVER_BG : BUTTON_BG);
		g.fillRoundRect(r.x, r.y, r.width, r.height, 6, 6);
	}

	private static void triangle(Graphics2D g, Rectangle r, boolean up)
	{
		int cx = r.x + r.width / 2;
		int cy = r.y + r.height / 2;
		int[] xs = {cx - 5, cx + 5, cx};
		int[] ys = up ? new int[]{cy + 3, cy + 3, cy - 3} : new int[]{cy - 3, cy - 3, cy + 3};
		g.fillPolygon(xs, ys, 3);
	}

	private static void drawCentered(Graphics2D g, String s, Rectangle r)
	{
		FontMetrics fm = g.getFontMetrics();
		g.drawString(s, r.x + (r.width - fm.stringWidth(s)) / 2, r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
	}

	private void drawLanguageMenu(Graphics2D g)
	{
		ZealgainsConfig.RulesLanguage[] langs = ZealgainsConfig.RulesLanguage.values();
		Rectangle first = menuItemBounds(0);
		int menuH = MENU_ITEM_H * langs.length;
		g.setColor(SHADOW);
		g.fillRoundRect(first.x + 2, first.y - 1, MENU_W, menuH + 8, 8, 8);
		g.setColor(INPUT_BG);
		g.fillRoundRect(first.x, first.y - 4, MENU_W, menuH + 8, 8, 8);
		g.setColor(BORDER);
		g.drawRoundRect(first.x, first.y - 4, MENU_W - 1, menuH + 7, 8, 8);
		g.setFont(UI_FONT);
		FontMetrics fm = g.getFontMetrics();
		for (int i = 0; i < langs.length; i++)
		{
			Rectangle r = menuItemBounds(i);
			boolean selected = langs[i] == language;
			if (selected || isHover(r))
			{
				g.setColor(selected ? FOCUS : BUTTON_HOVER_BG);
				g.fillRoundRect(r.x + 4, r.y + 1, r.width - 8, r.height - 2, 6, 6);
			}
			int baseline = r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2;
			g.setColor(selected ? HEADER : MUTED);
			g.drawString(langs[i].getCode(), r.x + 12, baseline);
			g.setColor(HEADER);
			g.drawString(langs[i].toString(), r.x + 40, baseline);
		}
	}

	// Each tab gets its label's width plus an equal share of the spare room; if the labels don't fit at 12 px they
	// drop to 11 px, and anything still too long is clipped
	private void layoutTabs(Graphics2D g)
	{
		tabRects.clear();
		int n = anchors.size();
		if (n == 0)
		{
			return;
		}
		int gap = 4;
		int pad = 14;
		int total = bounds.width - PAD * 2 - gap * (n - 1);
		tabFont = UI_BOLD;
		int[] widths = labelWidths(g, UI_BOLD, pad);
		if (sum(widths) > total)
		{
			tabFont = UI_BOLD.deriveFont(11f);
			widths = labelWidths(g, tabFont, 8);
		}
		int spare = total - sum(widths);
		int x = bounds.x + PAD;
		for (int i = 0; i < n; i++)
		{
			int w = spare >= 0 ? widths[i] + spare / n : Math.max(20, widths[i] * total / Math.max(1, sum(widths)));
			if (i == n - 1)
			{
				w = bounds.x + bounds.width - PAD - x;
			}
			tabRects.add(new Rectangle(x, tabsY(), w, TAB_H));
			x += w + gap;
		}
	}

	private int[] labelWidths(Graphics2D g, Font f, int pad)
	{
		FontMetrics fm = g.getFontMetrics(f);
		int[] widths = new int[anchors.size()];
		for (int i = 0; i < widths.length; i++)
		{
			widths[i] = fm.stringWidth(anchors.get(i).name) + pad;
		}
		return widths;
	}

	private static int sum(int[] values)
	{
		int total = 0;
		for (int v : values)
		{
			total += v;
		}
		return total;
	}

	private void drawTabs(Graphics2D g, Rectangle view)
	{
		layoutTabs(g);
		int active = activeTab(view);
		for (int i = 0; i < tabRects.size(); i++)
		{
			Rectangle r = tabRects.get(i);
			if (i == active)
			{
				g.setColor(TAB_ACTIVE_BG);
				g.fillRoundRect(r.x, r.y, r.width, r.height, 6, 6);
			}
			else if (isHover(r))
			{
				g.setColor(TAB_HOVER_BG);
				g.fillRoundRect(r.x, r.y, r.width, r.height, 6, 6);
			}
			g.setColor(i == active ? HEADER : MUTED);
			g.setFont(tabFont);
			Shape clip = g.getClip();
			g.clipRect(r.x, r.y, r.width, r.height);
			drawCentered(g, anchors.get(i).name, r);
			g.setClip(clip);
		}
	}

	// The section the reader is in: the last tab whose start is at or above the top of the view
	private int activeTab(Rectangle view)
	{
		if (clickedTab >= 0 && clickedTab < anchors.size() && scroll == clickedTabScroll)
		{
			return clickedTab;
		}
		int active = 0;
		for (int i = 0; i < anchors.size(); i++)
		{
			if (anchors.get(i).y <= scroll + 12)
			{
				active = i;
			}
		}
		return active;
	}

	// ── Layout ──

	// Wraps the rules to the column width at the current zoom. Only redone when either changes.
	private void layout(Graphics2D g, int width)
	{
		if (width == laidOutWidth && zoomIndex == laidOutZoom && language == laidOutLanguage)
		{
			return;
		}
		laidOutWidth = width;
		laidOutZoom = zoomIndex;
		laidOutLanguage = language;
		matchesDirty = true;

		List<Op> out = new ArrayList<>();
		List<Anchor> anchorsOut = new ArrayList<>();
		int y = 0;
		int boxIndex = -1;
		int boxTop = 0;
		int boxStyle = NO_BOX;
		for (int i = 0; i < paras.size(); i++)
		{
			Para p = paras.get(i);

			// Boxes: a placeholder is reserved at the start and filled in once the height is known.
			// A box ends at the first line outside it, or where a box of the other style starts.
			if (boxIndex >= 0 && p.kind != Kind.ANCHOR && p.box != boxStyle)
			{
				y += z(BOX_PAD) - 4;
				out.set(boxIndex, new Op(OpType.BOX, null, null, boxBar(boxStyle), 0, boxTop, width, y - boxTop, -1, 0));
				boxIndex = -1;
				boxStyle = NO_BOX;
				y += z(4);
			}
			if (p.boxed && boxIndex < 0)
			{
				boxIndex = out.size();
				boxStyle = p.box;
				out.add(null);
				boxTop = y;
				y += z(BOX_PAD) - 2;
			}

			switch (p.kind)
			{
				case ANCHOR:
					anchorsOut.add(new Anchor(p.label, Math.max(0, y - 4)));
					break;
				case GAP:
					y += z(GAP);
					break;
				case DIVIDER:
					y += z(4);
					out.add(new Op(OpType.RULE, null, null, DIVIDER, 0, y, Math.min(width, z(260)), 0, -1, 0));
					y += z(10);
					break;
				default:
					y = layoutPara(g, p, i, width, y, out);
					break;
			}
		}
		if (boxIndex >= 0)
		{
			y += z(BOX_PAD) - 4;
			out.set(boxIndex, new Op(OpType.BOX, null, null, boxBar(boxStyle), 0, boxTop, width, y - boxTop, -1, 0));
		}
		ops = out;
		anchors = anchorsOut;
		contentHeight = y + 4;
	}

	private static Color boxBar(int boxStyle)
	{
		return boxStyle == ZERO_BOX ? ZERO_BOX_BAR : BOX_BAR;
	}

	private int layoutPara(Graphics2D g, Para p, int paraIndex, int width, int y, List<Op> out)
	{
		boolean header = p.kind == Kind.HEADER;
		int size = z(header ? HEADER_SIZE : BODY_SIZE);
		Color color = header ? HEADER : p.kind == Kind.DETAIL ? DETAIL : TEXT;
		FontMetrics base = g.getFontMetrics(font(size, header, false));
		int lineH = base.getHeight() + z(header ? 4 : 3);
		int ascent = base.getAscent();

		int left = p.boxed ? z(BOX_PAD) + 4 : 0;
		int right = p.boxed ? z(BOX_PAD) : 0;
		int indent;
		switch (p.kind)
		{
			case BULLET:
				indent = z(BULLET_INDENT);
				break;
			case SUB_BULLET:
				indent = z(SUB_INDENT);
				break;
			case NUMBERED:
				indent = z(NUMBER_INDENT);
				break;
			case DETAIL:
				// Lined up with the text of the item above it
				indent = p.parent == Kind.SUB_BULLET ? z(SUB_INDENT)
					: p.parent == Kind.BULLET ? z(BULLET_INDENT)
					: p.parent == Kind.NUMBERED ? z(NUMBER_INDENT)
					: 0;
				break;
			default:
				indent = 0;
				break;
		}
		if (header)
		{
			y += z(4);
		}

		// Marker on the first line
		int dot = Math.max(4, z(6));
		int markerY = y + ascent - base.getAscent() / 3;
		if (p.kind == Kind.BULLET)
		{
			out.add(new Op(OpType.DOT, null, null, TEXT, left + z(8), markerY, dot, 0, -1, 0));
		}
		else if (p.kind == Kind.SUB_BULLET)
		{
			out.add(new Op(OpType.RING, null, null, TEXT, left + z(BULLET_INDENT) + z(8), markerY, dot, 0, -1, 0));
		}
		else if (p.kind == Kind.NUMBERED)
		{
			out.add(new Op(OpType.TEXT, p.label, font(size, true, false), TEXT, left, y + ascent, 0, 0, -1, 0));
		}

		int textX = left + indent;
		int avail = Math.max(40, width - textX - right);
		int underlineGap = Math.max(2, z(2));
		int underlineH = zoom() >= 1.25f ? 2 : 1;
		int x = 0;
		for (Word word : words(p.runs))
		{
			int ww = 0;
			for (Piece pc : word.pieces)
			{
				ww += g.getFontMetrics(pieceFont(pc.style, size, header)).stringWidth(pc.text);
			}
			Font spaceFont = word.spaceBefore != null ? pieceFont(word.spaceBefore, size, header) : null;
			int sw = x > 0 && spaceFont != null ? g.getFontMetrics(spaceFont).stringWidth(" ") : 0;
			if (x > 0 && x + sw + ww > avail)
			{
				y += lineH;
				x = 0;
				sw = 0;
			}
			int baseline = y + ascent;
			if (sw > 0)
			{
				Color spaceColor = word.spaceBefore.tint != null ? word.spaceBefore.tint : color;
				out.add(new Op(OpType.SPACE, " ", spaceFont, spaceColor, textX + x, baseline, sw, 0, paraIndex, word.spaceAt));
				if (word.spaceBefore.underline)
				{
					out.add(new Op(OpType.UNDERLINE, null, null, spaceColor, textX + x, baseline + underlineGap, sw, underlineH, -1, 0));
				}
				x += sw;
			}
			for (Piece pc : word.pieces)
			{
				Font f = pieceFont(pc.style, size, header);
				FontMetrics pfm = g.getFontMetrics(f);
				int pw = pfm.stringWidth(pc.text);
				Color pieceColor = pc.style.tint != null ? pc.style.tint : color;
				addTextWithTimes(out, pc, f, pfm, pieceColor, textX + x, baseline, paraIndex);
				if (pc.style.underline)
				{
					out.add(new Op(OpType.UNDERLINE, null, null, pieceColor, textX + x, baseline + underlineGap, pw, underlineH, -1, 0));
				}
				x += pw;
			}
		}
		y += lineH;
		if (header)
		{
			y += z(2);
		}
		return y + 1;
	}

	// One TEXT op per stretch of the piece, with game-clock times (e.g. "12:45" in "12:45.") in the TIME colour
	private static void addTextWithTimes(List<Op> out, Piece pc, Font f, FontMetrics fm, Color color, int x, int baseline,
		int paraIndex)
	{
		Matcher m = TIME_PATTERN.matcher(pc.text);
		int from = 0;
		while (m.find())
		{
			if (m.start() > from)
			{
				addText(out, pc, from, m.start(), f, fm, color, x, baseline, paraIndex);
			}
			addText(out, pc, m.start(), m.end(), f, fm, TIME, x, baseline, paraIndex);
			from = m.end();
		}
		if (from < pc.text.length())
		{
			addText(out, pc, from, pc.text.length(), f, fm, color, x, baseline, paraIndex);
		}
	}

	private static void addText(List<Op> out, Piece pc, int from, int to, Font f, FontMetrics fm, Color color, int x,
		int baseline, int paraIndex)
	{
		String part = pc.text.substring(from, to);
		int px = x + fm.stringWidth(pc.text.substring(0, from));
		out.add(new Op(OpType.TEXT, part, f, color, px, baseline, fm.stringWidth(part), 0, paraIndex, pc.start + from));
	}

	private static Font pieceFont(Run r, int size, boolean header)
	{
		return font(size, header || r.bold, r.italic);
	}

	// ── Search ──

	private void findMatches()
	{
		matchesDirty = false;
		matches = new ArrayList<>();
		matchesByPara.clear();
		String q = fold(query.toString().trim());
		if (q.isEmpty())
		{
			currentMatch = 0;
			return;
		}
		for (int i = 0; i < paras.size(); i++)
		{
			String text = paras.get(i).plain;
			int from = 0;
			int at;
			while (!text.isEmpty() && (at = text.indexOf(q, from)) >= 0)
			{
				Match mt = new Match(i, at, at + q.length(), matches.size());
				matches.add(mt);
				matchesByPara.computeIfAbsent(i, k -> new ArrayList<>()).add(mt);
				from = at + q.length();
			}
		}

		// Where each match sits, for scrolling to it
		for (Match mt : matches)
		{
			for (Op op : ops)
			{
				// Ops run in text order, so the first one ending past the match start holds it
				if ((op.type == OpType.TEXT || op.type == OpType.SPACE) && op.para == mt.para
					&& op.start + op.text.length() > mt.start)
				{
					mt.y = op.y - op.font.getSize();
					break;
				}
			}
		}
		if (currentMatch >= matches.size())
		{
			currentMatch = 0;
		}
	}

	private void queryChanged()
	{
		matchesDirty = true;
		currentMatch = 0;
		scrollToMatch = true;
	}

	private void stepMatch(int delta)
	{
		if (matches.isEmpty())
		{
			return;
		}
		currentMatch = Math.floorMod(currentMatch + delta, matches.size());
		scrollToMatch = true;
	}

	// ── Zoom ──

	// Returns true when the zoom changed (the caller saves it outside the lock)
	private boolean setZoom(int index)
	{
		index = clamp(index, 0, ZOOMS.length - 1);
		if (index == zoomIndex)
		{
			return false;
		}
		pendingScrollRatio = contentHeight > 0 ? scroll / (double) contentHeight : 0;
		zoomIndex = index;
		return true;
	}

	// ── Geometry ──

	private Rectangle closeBounds()
	{
		return new Rectangle(bounds.x + bounds.width - PAD + 4 - CLOSE_SIZE, bounds.y + (TITLE_H - CLOSE_SIZE) / 2 + 1,
			CLOSE_SIZE, CLOSE_SIZE);
	}

	private Rectangle titleBounds()
	{
		return new Rectangle(bounds.x, bounds.y, bounds.width, TITLE_H);
	}

	private int toolbarY()
	{
		return bounds.y + TITLE_H + 8;
	}

	private Rectangle zoomInBounds()
	{
		return new Rectangle(bounds.x + bounds.width - PAD - BTN_W, toolbarY(), BTN_W, CTRL_H);
	}

	private Rectangle zoomLabelBounds()
	{
		Rectangle in = zoomInBounds();
		return new Rectangle(in.x - 2 - ZOOM_LABEL_W, in.y, ZOOM_LABEL_W, CTRL_H);
	}

	private Rectangle zoomOutBounds()
	{
		Rectangle label = zoomLabelBounds();
		return new Rectangle(label.x - 2 - BTN_W, label.y, BTN_W, CTRL_H);
	}

	private Rectangle languageBounds()
	{
		Rectangle out = zoomOutBounds();
		return new Rectangle(out.x - 8 - LANG_W, out.y, LANG_W, CTRL_H);
	}

	// Drops down under the language button, right-aligned with it
	private Rectangle menuItemBounds(int i)
	{
		Rectangle lb = languageBounds();
		return new Rectangle(lb.x + lb.width - MENU_W, lb.y + lb.height + 8 + i * MENU_ITEM_H, MENU_W, MENU_ITEM_H);
	}

	private Rectangle nextBounds()
	{
		Rectangle lb = languageBounds();
		return new Rectangle(lb.x - 12 - BTN_W, lb.y, BTN_W, CTRL_H);
	}

	private Rectangle prevBounds()
	{
		Rectangle next = nextBounds();
		return new Rectangle(next.x - 4 - BTN_W, next.y, BTN_W, CTRL_H);
	}

	private Rectangle counterBounds()
	{
		Rectangle prev = prevBounds();
		return new Rectangle(prev.x - 4 - COUNTER_W, prev.y, COUNTER_W, CTRL_H);
	}

	private Rectangle searchBounds()
	{
		Rectangle counter = counterBounds();
		int left = bounds.x + PAD;
		return new Rectangle(left, toolbarY(), Math.max(60, counter.x - 4 - left), CTRL_H);
	}

	private Rectangle searchClearBounds()
	{
		Rectangle sb = searchBounds();
		return new Rectangle(sb.x + sb.width - 24, sb.y + 4, 20, sb.height - 8);
	}

	private int tabsY()
	{
		return toolbarY() + CTRL_H + 8;
	}

	private Rectangle gripBounds()
	{
		return new Rectangle(bounds.x + bounds.width - GRIP, bounds.y + bounds.height - GRIP, GRIP, GRIP);
	}

	private Rectangle viewBounds()
	{
		int top = tabsY() + TAB_H + 10;
		return new Rectangle(bounds.x + PAD, top, bounds.width - PAD * 2 + 6, bounds.y + bounds.height - GRIP - top);
	}

	private Rectangle trackBounds(Rectangle view)
	{
		return new Rectangle(view.x + view.width - SCROLLBAR_W, view.y, SCROLLBAR_W, view.height);
	}

	private int maxScroll(Rectangle view)
	{
		return Math.max(0, contentHeight - view.height);
	}

	// Null when everything fits
	private Rectangle thumbBounds(Rectangle view)
	{
		int max = maxScroll(view);
		if (max <= 0 || view.height <= 0)
		{
			return null;
		}
		Rectangle track = trackBounds(view);
		int thumbH = Math.max(MIN_THUMB, track.height * track.height / Math.max(1, contentHeight));
		thumbH = Math.min(thumbH, track.height);
		int thumbY = track.y + (int) ((long) (track.height - thumbH) * scroll / max);
		return new Rectangle(track.x, thumbY, SCROLLBAR_W, thumbH);
	}

	// The game area in the same coordinates as overlays and (translated) mouse events
	private Dimension canvasSize()
	{
		if (client.isStretchedEnabled())
		{
			Dimension real = client.getRealDimensions();
			if (real != null)
			{
				return real;
			}
		}
		return new Dimension(client.getCanvasWidth(), client.getCanvasHeight());
	}

	// Keeps the window at least its minimum size and fully on screen
	private void clampBounds()
	{
		Dimension canvas = canvasSize();
		if (canvas.width <= 0 || canvas.height <= 0)
		{
			return;
		}
		bounds.width = clamp(bounds.width, Math.min(MIN_W, canvas.width), canvas.width);
		bounds.height = clamp(bounds.height, Math.min(MIN_H, canvas.height), canvas.height);
		bounds.x = clamp(bounds.x, 0, canvas.width - bounds.width);
		bounds.y = clamp(bounds.y, 0, canvas.height - bounds.height);
	}

	private static int clamp(int v, int min, int max)
	{
		return Math.max(min, Math.min(max, v));
	}

	// ── Saved position/size/zoom ──

	private void loadSettings()
	{
		loaded = true;

		String z = configManager.getConfiguration(CONFIG_GROUP, ZOOM_KEY);
		if (z != null)
		{
			try
			{
				zoomIndex = clamp(Integer.parseInt(z.trim()), 0, ZOOMS.length - 1);
			}
			catch (NumberFormatException ignored)
			{
				// Keeps 100%
			}
		}

		String saved = configManager.getConfiguration(CONFIG_GROUP, BOUNDS_KEY);
		if (saved != null)
		{
			String[] p = saved.split(",");
			if (p.length == 4)
			{
				try
				{
					bounds.setBounds(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()),
						Integer.parseInt(p[2].trim()), Integer.parseInt(p[3].trim()));
					return;
				}
				catch (NumberFormatException ignored)
				{
					// Falls through to the default
				}
			}
		}
		Dimension canvas = canvasSize();
		bounds.setBounds(Math.max(0, (canvas.width - DEFAULT_W) / 2), Math.max(0, (canvas.height - DEFAULT_H) / 2),
			DEFAULT_W, DEFAULT_H);
	}

	private void saveZoom(int index)
	{
		configManager.setConfiguration(CONFIG_GROUP, ZOOM_KEY, index);
	}

	// Saves the zoom/language picked by a click (ConfigManager fires ConfigChanged right away)
	private MouseEvent finishPress(MouseEvent e, Integer zoomToSave, ZealgainsConfig.RulesLanguage languageToSave)
	{
		if (zoomToSave != null)
		{
			saveZoom(zoomToSave);
		}
		if (languageToSave != null)
		{
			configManager.setConfiguration(CONFIG_GROUP, LANGUAGE_KEY, languageToSave);
		}
		return e;
	}

	// ── Mouse ──
	// Appended to the MouseManager list so Stretched Mode has already translated the coordinates.

	final MouseListener mouseListener = new MouseAdapter()
	{
		@Override
		public MouseEvent mousePressed(MouseEvent e)
		{
			Integer zoomToSave = null;
			ZealgainsConfig.RulesLanguage languageToSave = null;
			synchronized (ZealgainsRulesWindow.this)
			{
				Point p = e.getPoint();

				// Any click outside the search box stops typing, wherever it lands
				if (searchFocused && !(shown() && searchBounds().contains(p)))
				{
					searchFocused = false;
				}

				if (!shown() || !bounds.contains(p))
				{
					languageMenuOpen = false;
					return e;
				}
				pressInside = true;
				e.consume();

				// While the language menu is open, any click closes it; a click on an entry also picks that language
				if (languageMenuOpen)
				{
					languageMenuOpen = false;
					ZealgainsConfig.RulesLanguage[] langs = ZealgainsConfig.RulesLanguage.values();
					for (int i = 0; i < langs.length; i++)
					{
						if (menuItemBounds(i).contains(p) && langs[i] != language)
						{
							languageToSave = langs[i];
							language = langs[i];
							scroll = 0;
							clickedTab = -1;
						}
					}
					return finishPress(e, null, languageToSave);
				}

				if (!SwingUtilities.isLeftMouseButton(e))
				{
					return e;
				}

				Rectangle view = viewBounds();
				Rectangle thumb = thumbBounds(view);
				if (closeBounds().contains(p))
				{
					close();
				}
				else if (query.length() > 0 && searchClearBounds().contains(p))
				{
					query.setLength(0);
					searchFocused = true;
					queryChanged();
				}
				else if (searchBounds().contains(p))
				{
					searchFocused = true;
				}
				else if (languageBounds().contains(p))
				{
					languageMenuOpen = true;
					searchFocused = false;
				}
				else if (prevBounds().contains(p))
				{
					stepMatch(-1);
				}
				else if (nextBounds().contains(p))
				{
					stepMatch(1);
				}
				else if (zoomOutBounds().contains(p))
				{
					zoomToSave = setZoom(zoomIndex - 1) ? zoomIndex : null;
				}
				else if (zoomInBounds().contains(p))
				{
					zoomToSave = setZoom(zoomIndex + 1) ? zoomIndex : null;
				}
				else if (zoomLabelBounds().contains(p))
				{
					zoomToSave = setZoom(DEFAULT_ZOOM) ? zoomIndex : null;
				}
				else if (p.y >= tabsY() && p.y < tabsY() + TAB_H && tabAt(p) >= 0)
				{
					int tab = tabAt(p);
					scroll = clamp(anchors.get(tab).y, 0, maxScroll(view));
					clickedTab = tab;
					clickedTabScroll = scroll;
				}
				else if (gripBounds().contains(p))
				{
					startDrag(Drag.RESIZE, p);
				}
				else if (thumb != null && thumb.contains(p))
				{
					startDrag(Drag.SCROLLBAR, p);
				}
				else if (thumb != null && trackBounds(view).contains(p))
				{
					// Click on the track: jump a page towards the click
					scroll = clamp(scroll + (p.y < thumb.y ? -view.height : view.height), 0, maxScroll(view));
				}
				else if (titleBounds().contains(p))
				{
					startDrag(Drag.MOVE, p);
				}
			}
			return finishPress(e, zoomToSave, languageToSave);
		}

		@Override
		public MouseEvent mouseDragged(MouseEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				if (drag != Drag.NONE)
				{
					Point p = e.getPoint();
					int dx = p.x - dragStart.x;
					int dy = p.y - dragStart.y;
					switch (drag)
					{
						case MOVE:
							bounds.setLocation(dragStartBounds.x + dx, dragStartBounds.y + dy);
							break;
						case RESIZE:
							bounds.setSize(Math.max(MIN_W, dragStartBounds.width + dx), Math.max(MIN_H, dragStartBounds.height + dy));
							break;
						case SCROLLBAR:
							Rectangle view = viewBounds();
							Rectangle thumb = thumbBounds(view);
							if (thumb != null)
							{
								int travel = view.height - thumb.height;
								if (travel > 0)
								{
									scroll = clamp(dragStartScroll + (int) ((long) dy * maxScroll(view) / travel), 0, maxScroll(view));
								}
							}
							break;
						default:
							break;
					}
					clampBounds();
				}
				if (pressInside)
				{
					e.consume();
				}
				return e;
			}
		}

		@Override
		public MouseEvent mouseReleased(MouseEvent e)
		{
			Rectangle toSave = null;
			synchronized (ZealgainsRulesWindow.this)
			{
				if (drag == Drag.MOVE || drag == Drag.RESIZE)
				{
					toSave = new Rectangle(bounds);
				}
				drag = Drag.NONE;
				if (pressInside)
				{
					pressInside = false;
					e.consume();
				}
			}
			if (toSave != null)
			{
				configManager.setConfiguration(CONFIG_GROUP, BOUNDS_KEY,
					toSave.x + "," + toSave.y + "," + toSave.width + "," + toSave.height);
			}
			return e;
		}

		@Override
		public MouseEvent mouseClicked(MouseEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				if (shown() && bounds.contains(e.getPoint()))
				{
					e.consume();
				}
				return e;
			}
		}

		@Override
		public MouseEvent mouseMoved(MouseEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				hover = shown() && bounds.contains(e.getPoint()) ? e.getPoint() : null;
				return e;
			}
		}
	};

	private int tabAt(Point p)
	{
		for (int i = 0; i < tabRects.size() && i < anchors.size(); i++)
		{
			if (tabRects.get(i).contains(p))
			{
				return i;
			}
		}
		return -1;
	}

	// Mouse wheel scrolls; Ctrl + wheel zooms
	final MouseWheelListener wheelListener = e ->
	{
		Integer zoomToSave = null;
		synchronized (ZealgainsRulesWindow.this)
		{
			if (!shown() || !bounds.contains(e.getPoint()))
			{
				return e;
			}
			e.consume();
			if (e.isControlDown())
			{
				int step = e.getWheelRotation() < 0 ? 1 : -1;
				zoomToSave = setZoom(zoomIndex + step) ? zoomIndex : null;
			}
			else
			{
				Rectangle view = viewBounds();
				scroll = clamp(scroll + (int) Math.round(e.getPreciseWheelRotation() * SCROLL_STEP), 0, maxScroll(view));
			}
		}
		if (zoomToSave != null)
		{
			saveZoom(zoomToSave);
		}
		return e;
	};

	// ── Keyboard: only while the search box is being typed in ──

	final KeyListener keyListener = new KeyListener()
	{
		@Override
		public void keyTyped(KeyEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				if (!searchFocused)
				{
					return;
				}
				char c = e.getKeyChar();
				if (c != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(c) && !e.isControlDown() && !e.isAltDown()
					&& query.length() < MAX_QUERY)
				{
					query.append(c);
					queryChanged();
				}
				e.consume();
			}
		}

		@Override
		public void keyPressed(KeyEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				if (!searchFocused)
				{
					// While the window is open: Ctrl+F jumps to the search box, Esc closes the language menu or the window
					if (shown() && e.isControlDown() && e.getKeyCode() == KeyEvent.VK_F)
					{
						searchFocused = true;
						languageMenuOpen = false;
						e.consume();
					}
					else if (shown() && e.getKeyCode() == KeyEvent.VK_ESCAPE && !e.isControlDown() && !e.isAltDown())
					{
						if (languageMenuOpen)
						{
							languageMenuOpen = false;
						}
						else
						{
							close();
						}
						e.consume();
					}
					return;
				}
				switch (e.getKeyCode())
				{
					case KeyEvent.VK_BACK_SPACE:
						if (query.length() > 0)
						{
							if (e.isControlDown())
							{
								query.setLength(0);
							}
							else
							{
								query.setLength(query.length() - 1);
							}
							queryChanged();
						}
						break;
					case KeyEvent.VK_ENTER:
						stepMatch(e.isShiftDown() ? -1 : 1);
						break;
					case KeyEvent.VK_ESCAPE:
						searchFocused = false;
						break;
					default:
						break;
				}
				e.consume();
			}
		}

		@Override
		public void keyReleased(KeyEvent e)
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				if (searchFocused)
				{
					e.consume();
				}
			}
		}

		@Override
		public void focusLost()
		{
			synchronized (ZealgainsRulesWindow.this)
			{
				searchFocused = false;
			}
		}
	};

	private void startDrag(Drag type, Point p)
	{
		drag = type;
		dragStart = p;
		dragStartBounds = new Rectangle(bounds);
		dragStartScroll = scroll;
	}
}
