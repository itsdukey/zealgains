package com.zealgains;

import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.FlashNotification;
import net.runelite.client.config.Notification;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

import java.awt.Color;

@ConfigGroup("zealgains")
public interface ZealgainsConfig extends Config
{
	enum DisplayMode
	{
		NONE,
		SIDE_PANEL,
		OVERLAY,
		BOTH
	}

	enum DumpAlertMode
	{
		AUTO,
		ALL
	}

	enum DumpOverlayFilter
	{
		ALWAYS,
		SMART_FILTER
	}

	enum OverlayFont
	{
		DEFAULT,
		SMALL,
		REGULAR,
		BOLD
	}

	// Own copy of RuneLite's FlashNotification so the "until cancelled" options can be relabelled.
	// Constant names match FlashNotification's so the mapping below is one-to-one.
	enum ActivityFlash
	{
		DISABLED("Disabled", FlashNotification.DISABLED),
		FLASH_TWO_SECONDS("Flash for 2 seconds", FlashNotification.FLASH_TWO_SECONDS),
		SOLID_TWO_SECONDS("Solid for 2 seconds", FlashNotification.SOLID_TWO_SECONDS),
		FLASH_UNTIL_CANCELLED("Flash until interaction", FlashNotification.FLASH_UNTIL_CANCELLED),
		SOLID_UNTIL_CANCELLED("Solid until interaction", FlashNotification.SOLID_UNTIL_CANCELLED);

		private final String label;
		final FlashNotification flash;

		ActivityFlash(String label, FlashNotification flash)
		{
			this.label = label;
			this.flash = flash;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	// Kick Log time/date formats. Constant names match the old Kick History plugin's, so its saved
	// settings can be imported as-is (see ZealgainsKickLog.importKickHistorySettings).
	enum KickLogTimeFormat
	{
		TWELVE_HOUR("12-hour (7:12 PM)"),
		TWENTY_FOUR_HOUR("24-hour (19:12)");

		private final String label;

		KickLogTimeFormat(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	// Language of the in-game "ZG Rules" window (ZealgainsRulesWindow holds the translations)
	enum RulesLanguage
	{
		ENGLISH("English", "EN"),
		SPANISH("Español", "ES"),
		FRENCH("Français", "FR"),
		DUTCH("Nederlands", "NL");

		private final String label;
		private final String code;

		RulesLanguage(String label, String code)
		{
			this.label = label;
			this.code = code;
		}

		String getCode()
		{
			return code;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	enum KickLogDateFormat
	{
		NUMERIC("Numeric (05/11/2026)"),
		NAMED("Named (May 11th)");

		private final String label;

		KickLogDateFormat(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	// ─────────────────────────────────────────────
	// TOP-LEVEL NOTICE (no section — appears above all sections)
	// ─────────────────────────────────────────────

	@ConfigItem(
			keyName = "topNotice",
			name = "<html><body width='170'>"
					+ "<font color='#FFA500'><b>⚠ Read first:</b><br>"
					+ "• Rules Guide<br>"
					+ "• Valid Callouts</font>"
					+ "</body></html>",
			description = "",
			position = 0
	)
	default boolean topNotice()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// GENERAL SETTINGS
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "General Settings",
			description = "Display and in-game alert options",
			position = 3
	)
	String generalSection = "generalSection";

	@ConfigItem(
			keyName = "enableFragging",
			name = "Enable Fragging Features",
			description = "<html>Master toggle for the frag-calling system. Turn <b>off</b> to hide the call tracker overlay "
					+ "and disable dump-ready alerts and the kill-5 pre-warning.<br><br>"
					+ "The <b>Do Not Dump</b> obelisk warning still shows, but Sacrifice will no longer be deprioritized — dumps are not blocked.</html>",
			position = 0,
			section = generalSection
	)
	default boolean enableFragging()
	{
		return true;
	}

	@ConfigItem(
			keyName = "displayMode",
			name = "Display Mode",
			description = "Choose where to display the call tracker",
			position = 1,
			section = generalSection
	)
	default DisplayMode displayMode()
	{
		return DisplayMode.OVERLAY;
	}

	@ConfigItem(
			keyName = "compactOverlay",
			name = "Compact Overlay",
			description = "<html>Packs each Red/Blue call slot onto a single side-by-side line instead of two stacked team lists, "
					+ "and hides a call row entirely once neither team has claimed that slot.<br><br>"
					+ "Cuts the overlay's on-screen height significantly — useful on RuneLite's Fixed/Classic client layout where "
					+ "screen space is tight. Runners are also collapsed onto one combined line.</html>",
			position = 2,
			section = generalSection
	)
	default boolean compactOverlay()
	{
		return false;
	}

	@ConfigItem(
			keyName = "overlayFont",
			name = "Overlay Font",
			description = "<html>Font used for the call tracker overlay. <b>Small</b> makes the overlay noticeably smaller; "
					+ "<b>Default</b> follows RuneLite's own overlay font setting.<br><br>"
					+ "The panel border always resizes to fit the text.</html>",
			position = 3,
			section = generalSection
	)
	default OverlayFont overlayFont()
	{
		return OverlayFont.DEFAULT;
	}

	@ConfigItem(
			keyName = "autoClear",
			name = "Auto-Clear on Game End",
			description = "Automatically clear the tracker when the Soul Wars game ends",
			position = 4,
			section = generalSection
	)
	default boolean autoClear()
	{
		return true;
	}

	@ConfigItem(
			keyName = "showGameSummary",
			name = "End-of-Game Summary",
			description = "Print a call and score summary to chat when the game ends (requires Auto-Clear)",
			position = 5,
			section = generalSection
	)
	default boolean showGameSummary()
	{
		return true;
	}

	@ConfigItem(
			keyName = "summaryLastFollowed",
			name = "Summary: Last Followed",
			description = "Add a \"Last followed\" line to the End-of-Game Summary: the last player you right-clicked "
					+ "\u2192 Follow during the game, and the game time when you did",
			position = 6,
			section = generalSection
	)
	default boolean summaryLastFollowed()
	{
		return false;
	}

	@ConfigItem(
			keyName = "showGameStatus",
			name = "Show Timer & Score",
			description = "Display the live game timer and current kill score in the overlay and side panel",
			position = 7,
			section = generalSection
	)
	default boolean showGameStatus()
	{
		return true;
	}

	@ConfigItem(
			keyName = "hideOutsideSoulWars",
			name = "Hide Overlay Outside Game",
			description = "Only show the on-screen overlay when inside a Soul Wars game",
			position = 8,
			section = generalSection
	)
	default boolean hideOutsideSoulWars()
	{
		return true;
	}

	@ConfigItem(
			keyName = "avatarAlertChat",
			name = "Dump Alert (Chat)",
			description = "<html>Shows a team-directed chat message when the avatar is ready to dump (e.g. <b>Red team: Avatar is ready for the 3rd dump</b>).<br><br>"
					+ "Toggle off to silence in-game chat messages while keeping the RuneLite notification (controlled separately below).</html>",
			position = 9,
			section = generalSection
	)
	default boolean avatarAlertChat()
	{
		return true;
	}

	@ConfigItem(
			keyName = "avatarAlerts",
			name = "Dump Alert (Notification)",
			description = "<html>Sends a RuneLite popup or sound notification when it is time to dump.<br><br>"
					+ "The chat message is controlled separately by <b>Dump Alert (Chat)</b> above.<br><br>"
					+ "Requires 16+ soul fragments. Kill 1 suppressed. Kill 5 fires only when the dump window opens (5:00, or 4:45 with 40+ players in the game).</html>",
			position = 10,
			section = generalSection
	)
	default Notification avatarAlerts()
	{
		return Notification.OFF;
	}

	@ConfigItem(
			keyName = "showKill5PreWarning",
			name = "Kill-5 Pre-Warning",
			description = "<html>Fires a chat warning at <b>5:15</b> and again at <b>5:05</b> when kill 5 is next but the dump window has not opened yet.<br><br>"
					+ "Winning team sees the exact safe time (<b>Do not dump until 5:00 on the timer</b>). Losing team sees nothing.</html>",
			position = 11,
			section = generalSection
	)
	default boolean showKill5PreWarning()
	{
		return true;
	}

	@ConfigItem(
			keyName = "showFragCount",
			name = "Show Fragment Count",
			description = "<html>Adds a <b>Frags: ##</b> line to the overlay showing your current soul fragment count during a game.<br><br>"
					+ "Useful for tracking whether you have the 16-fragment minimum needed for a dump.</html>",
			position = 12,
			section = generalSection
	)
	default boolean showFragCount()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// GENERAL SETTINGS GUIDE
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "General Settings Guide",
			description = "Commands, overlay behaviour, and alert reference",
			position = 4,
			closedByDefault = true
	)
	String generalGuideSection = "generalGuideSection";

	@ConfigItem(
			keyName = "guideGeneral",
			name = "<html><body width='170'>"
					+ "<font color='#87CEEB'><b>── General Settings ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "<font color='#FFB347'>Enable Fragging Features</font><br>"
					+ "Master toggle for the frag-calling system. Turn off to hide the call tracker overlay and disable dump-ready alerts and the kill-5 pre-warning. "
					+ "The Do Not Dump obelisk warning still shows, but Sacrifice is no longer deprioritized.<br><br>"
					+ "<font color='#FFB347'>Compact Overlay</font><br>"
					+ "Packs each Red/Blue call slot onto one side-by-side line instead of two stacked team lists, and hides a row entirely once neither team has claimed that slot. "
					+ "Runners are also collapsed onto a single combined line. Cuts the overlay's height significantly.<br><br>"
					+ "<font color='#FFB347'>Overlay Font</font><br>"
					+ "Picks the overlay's font from RuneLite's built-in fonts. <b>Small</b> shrinks the overlay further; <b>Default</b> follows RuneLite's own "
					+ "overlay font setting. The border automatically resizes to fit the text. Hold <b>Alt</b> and drag the overlay to move it on screen.<br><br>"
					+ "<font color='#FFB347'>End-of-Game Summary</font><br>"
					+ "Prints caller assignments, final score, and time remaining to chat at game end. <b>Requires Auto-Clear to be enabled.</b><br><br>"
					+ "<font color='#FFB347'>Summary: Last Followed</font><br>"
					+ "Off by default. Adds a <b>Last followed</b> line to the summary: the last player you right-clicked and chose "
					+ "<b>Follow</b> on during the game, with the game time when you did. Only follows inside a Soul Wars game count.<br><br>"
					+ "<font color='#FFB347'>Dump Alert (Chat)</font><br>"
					+ "Shows a team-directed chat message when the avatar is ready to dump (e.g. <b>Red team: Avatar is ready for the 3rd dump</b>). "
					+ "Toggle off to silence in-game chat while keeping the RuneLite notification below.<br><br>"
					+ "<font color='#FFB347'>Dump Alert (Notification)</font><br>"
					+ "Sends a RuneLite popup or sound when it is time to dump. The chat message is controlled separately above. "
					+ "Requires 16+ soul fragments. Kill 1 suppressed. Kill 5 fires only when the dump window opens (5:00, or 4:45 with 40+ players in the game).<br><br>"
					+ "<font color='#FFB347'>Kill-5 Pre-Warning</font><br>"
					+ "Fires a chat warning at 5:15 and again at 5:05 when kill 5 is next but the dump window has not opened yet. "
					+ "Winning team sees the safe dump time. Losing team sees nothing.<br><br>"
					+ "<font color='#FFB347'>Do Not Dump Warning</font><br>"
					+ "Draws a red tile and DO NOT DUMP text over the Soul Obelisk when dumping would be wasted. "
					+ "Activates when the obelisk is white (uncontrolled), the wrong color for your team, your color but avatar not at full HP+strength, "
					+ "or you are in the game without a specific kill call.<br><br>"
					+ "<font color='#FFB347'>Prevent Dumps When Not Ready</font><br>"
					+ "Deprioritizes the Sacrifice option on the obelisk while the warning is active — Walk Here becomes the default left-click. "
					+ "Right-click Sacrifice still works. Fires under the same conditions as the warning above.<br><br>"
					+ "<font color='#FFB347'>Dump Warning Visibility</font><br>"
					+ "<b>Always</b> — warning applies to everyone, including spectators and players with no calls.<br>"
					+ "<b>Smart Filter</b> — only applies when the plugin can detect you are actively playing (varbit, cape, or call history). "
					+ "Spectators will not see the warning or have Sacrifice deprioritized.<br><br>"
					+ "<font color='#FFB347'>Avatar Respawn Timer</font><br>"
					+ "Shows a countdown over the Soul Obelisk until the avatar your team is fragging respawns (20s after it dies). "
					+ "You only see your own team's target avatar, and only while you have a kill call or runner signup.<br><br>"
					+ "<font color='#FFB347'>Alert at Time</font><br>"
					+ "Type a time like <b>12:50</b> and you get a chat alert when the in-game timer (time left) reaches it. "
					+ "Separate multiple times with commas (<b>12:50, 5:30</b>). Leave empty to turn off. "
					+ "A RuneLite popup or sound can be added with <b>Alert at Time (Notification)</b>.<br><br>"
					+ "<font color='#FFB347'>Activity Warning</font><br>"
					+ "Turn on <b>Enable Activity Warning</b> and you get a chat alert when your activity bar drops to <b>Activity Warning %</b> (default 20%), "
					+ "before you are kicked for inactivity. Add a RuneLite popup or sound with <b>Activity Warning (Notification)</b>, and pick how the screen flashes with "
					+ "<b>Activity Warning (Flash Screen)</b> — <b>Until interaction</b> keeps flashing until you move the mouse or press a key.<br><br>"
					+ "</font></body></html>",
			description = "",
			position = 0,
			section = generalGuideSection
	)
	default boolean guideGeneral()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// KICK LOG (merged in from the Kick History plugin)
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "Kick Log",
			description = "Log your own Friends Chat kicks to a side panel and a Discord webhook",
			position = 8,
			closedByDefault = true
	)
	String kickLogSection = "kickLogSection";

	@ConfigItem(
			keyName = "kickLogNotice",
			name = "<html><body width='170'>"
					+ "<font color='#A0A0A0'>For ranks who can <b>kick</b> from the FC. Logs only <b>your own</b> kicks, "
					+ "and only once the server confirms the kick went through.<br><br>"
					+ "Replaces the separate <b>Kick History</b> plugin. Its settings are copied here automatically; "
					+ "uninstall it once this is on, or every kick is posted twice.</font>"
					+ "</body></html>",
			description = "",
			position = -1,
			section = kickLogSection
	)
	default boolean kickLogNotice()
	{
		return false;
	}

	@ConfigItem(
			keyName = "kickLogEnabled",
			name = "Enable Kick Log",
			description = "<html>Turns the Kick Log on: a side panel list of the players you kick, and (optionally) a Discord card.<br><br>"
					+ "A kick is logged only when you click <b>Kick</b> on a player in a Target FC, the server replies "
					+ "<i>\"Your request to kick/ban this user was successful.\"</i>, and that player leaves the FC.</html>",
			position = 0,
			section = kickLogSection
	)
	default boolean kickLogEnabled()
	{
		return false;
	}

	@ConfigItem(
			keyName = "kickLogTargetFc",
			name = "Target FC Name",
			description = "<html>Owner name(s) of the Friends Chat(s) to log kicks in, separated by commas "
					+ "(e.g. <b>zealgains, zeal_gains</b>).<br><br>Nothing is logged while this is empty.</html>",
			position = 1,
			section = kickLogSection
	)
	default String kickLogTargetFc()
	{
		return "";
	}

	@ConfigItem(
			keyName = "kickLogShowPanel",
			name = "Show Side Panel Icon",
			description = "Show the Kick Log icon in the sidebar (a list of this session's kicks with Copy All / Clear Log). "
					+ "The list's time and date formats are picked at the top of that panel.",
			position = 2,
			section = kickLogSection
	)
	default boolean kickLogShowPanel()
	{
		return false;
	}

	@ConfigItem(
			keyName = "kickLogTimeFormat",
			name = "Panel Time Format",
			description = "Time format in the Kick Log panel. Set from the dropdown in the panel itself.",
			position = 3,
			section = kickLogSection,
			hidden = true
	)
	default KickLogTimeFormat kickLogTimeFormat()
	{
		return KickLogTimeFormat.TWELVE_HOUR;
	}

	@ConfigItem(
			keyName = "kickLogDateFormat",
			name = "Panel Date Format",
			description = "Date format in the Kick Log panel. Set from the dropdown in the panel itself.",
			position = 4,
			section = kickLogSection,
			hidden = true
	)
	default KickLogDateFormat kickLogDateFormat()
	{
		return KickLogDateFormat.NAMED;
	}

	@ConfigItem(
			keyName = "kickLogWebhookEnabled",
			name = "Enable Discord Webhook",
			description = "<html>Post kicks to Discord. The card appears as soon as your first kick goes through, and "
					+ "each further kick is added to it until you stop clicking Kick for the <b>Card Group Time</b> (retries count) "
					+ "and 5 seconds pass without a kick going through.<br><br>"
					+ "Players on the AKL get their own <b>User on AKL</b> card straight away. This uses the ban list loaded by "
					+ "<b>Enable Ban List Highlight</b> (ZG Ranks Settings); with that off, they're grouped like any other kick.</html>",
			position = 5,
			section = kickLogSection
	)
	default boolean kickLogWebhookEnabled()
	{
		return false;
	}

	@ConfigItem(
			keyName = "kickLogWebhookUrl",
			name = "Discord Webhook URL",
			description = "<html>Discord channel → Edit Channel → Integrations → Webhooks → New Webhook → Copy Webhook URL.<br><br>"
					+ "A green <b>Kick Log Connected</b> card is posted when you paste a new URL or turn the webhook on.</html>",
			position = 6,
			section = kickLogSection,
			secret = true
	)
	default String kickLogWebhookUrl()
	{
		return "";
	}

	@ConfigItem(
			keyName = "kickLogCardGroupSeconds",
			name = "Card Group Time",
			description = "<html>How long the Discord card stays open after your last <b>Kick</b> click (retries count). "
					+ "Kicks within this time are added to the same card; kicking again after it starts a new card.<br><br>"
					+ "15 to 45 seconds. Raise it if one sweep keeps splitting into two cards.</html>",
			position = 7,
			section = kickLogSection
	)
	@Range(min = 15, max = 45)
	@Units(Units.SECONDS)
	default int kickLogCardGroupSeconds()
	{
		return 20;
	}

	// ─────────────────────────────────────────────
	// OVERLAY USAGE
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "Overlay Usage",
			description = "How to read the on-screen call tracker overlay",
			position = 9,
			closedByDefault = true
	)
	String overlayGuideSection = "overlayGuideSection";

	@ConfigItem(
			keyName = "guideOverlay",
			name = "<html><body width='170'>"
					+ "<font color='#87CEEB'><b>── Call Rules ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "Calls must be in order — each slot requires the previous to be filled first.<br><br>"
					+ "Max 3 calls per player before 12:00 on the timer.<br><br>"
					+ "Each player locks to one team per game — first call decides it.<br><br>"
					+ "B5 is valid only after 12:00 and only if R5 is unclaimed.<br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── Valid Callouts ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "Your call must be the <b>start</b> of your message:<br><br>"
					+ "<font color='#FFB347'>Single</font><br>"
					+ "r1 &nbsp;r2 &nbsp;r3 &nbsp;r4 &nbsp;r5<br>"
					+ "b1 &nbsp;b2 &nbsp;b3 &nbsp;b4 &nbsp;b5*<br><br>"
					+ "<font color='#FFB347'>Multiple</font> — r12, r1r2, r123, r1r2r3 (compact or spaced)<br><br>"
					+ "<font color='#A0A0A0'>*b5 only valid after 12:00, only if R5 is unclaimed.</font><br><br>"
					+ "<font color='#A0A0A0'>Anything you add after your call (e.g. <b>r1 ty</b>) is fine, as long as it doesn't contain a word the plugin treats as a red flag — see Valid Callouts → Invalid examples for the full list.</font><br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── Runners ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "A <b>Runners</b> section appears at the bottom of the overlay when at least one player has signed up as a frag runner.<br><br>"
					+ "Red runners and blue runners are listed separately under their team color.<br><br>"
					+ "Runner sign-up formats: <font color='#FFB347'>^r &nbsp;r^ &nbsp;&gt;r &nbsp;r&gt;</font> (red) <br> <font color='#FFB347'>^b &nbsp;b^ &nbsp;&gt;b &nbsp;b&gt;</font> (blue)<br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── Obelisk Warning ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "A separate <b>obelisk overlay</b> draws a red tile highlight and <b>DO NOT DUMP</b> text directly over the Soul Obelisk in-game when dumping would be wasted.<br><br>"
					+ "It activates when any of the following are true:<br>"
					+ "• Obelisk is <b>white</b> (uncontrolled)<br>"
					+ "• Obelisk is the <b>wrong color</b> for your team<br>"
					+ "• Obelisk is your color but the <b>avatar isn't at full HP+strength</b><br>"
					+ "• You are <b>in the game without a specific kill call</b><br><br>"
					+ "When <b>Prevent Dumps When Not Ready</b> is on, the <b>Sacrifice</b> option is also moved off left-click on the obelisk while the warning is active — right-click Sacrifice still works.<br><br>"
					+ "Use <b>Dump Warning Visibility</b> (Always / Smart Filter) to control whether the warning shows to everyone or only to players with active calls.<br><br>"
					+ "</font></body></html>",
			description = "",
			position = 0,
			section = overlayGuideSection
	)
	default boolean guideOverlay()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// ZG RANKS SETTINGS
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "ZG Ranks Settings",
			description = "Friends Chat moderation tools — ban list, highlights, and call rule alerts",
			position = 6,
			closedByDefault = true
	)
	String ranksSection = "ranksSection";

	@ConfigItem(
			keyName = "ranksNotice",
			name = "<html><body width='170'>"
					+ "<font color='#A0A0A0'>ZG Ranks Settings and below are intended for "
					+ "<b>ZG Star Ranks</b> only.</font>"
					+ "</body></html>",
			description = "",
			position = -1,
			section = ranksSection
	)
	default boolean ranksNotice()
	{
		return false;
	}

	@ConfigItem(
			keyName = "ruleBreakAlertChat",
			name = "Rule Break Alert (Chat)",
			description = "<html>Shows a red chat message when a call rule is broken — out-of-order calls, team lock violations, 3-call cap, cross-world calls, and disconnect notices.<br><br>"
					+ "Toggle off to silence in-game chat alerts while keeping the RuneLite notification (controlled separately below).</html>",
			position = 0,
			section = ranksSection
	)
	default boolean ruleBreakAlertChat()
	{
		return false;
	}

	@ConfigItem(
			keyName = "enableNotifications",
			name = "Rule Break Alert (Notification)",
			description = "Send a RuneLite notification (sound/banner) when someone breaks a call rule",
			position = 1,
			section = ranksSection
	)
	default Notification enableNotifications()
	{
		return Notification.OFF;
	}

	@ConfigItem(
			keyName = "alertCrossWorld",
			name = "Alert Cross-World Calls",
			description = "Ignores and alerts you when someone makes a fake call from another world",
			position = 2,
			section = ranksSection
	)
	default boolean alertCrossWorld()
	{
		return false;
	}

	@ConfigItem(
			keyName = "highlightOnFl",
			name = "Highlight if on FL",
			description = "Highlights players who are on your Friends List",
			position = 3,
			section = ranksSection
	)
	default boolean highlightOnFl()
	{
		return false;
	}

	@ConfigItem(
			keyName = "flHighlightColor",
			name = "FL Highlight Color",
			description = "Color to highlight players on your Friends List",
			position = 4,
			section = ranksSection
	)
	default Color flHighlightColor()
	{
		return Color.GREEN;
	}

	@ConfigItem(
			keyName = "pmCheckerHighlight",
			name = "PM Checker Highlight",
			description = "Highlights online friends in the Friends Chat",
			position = 5,
			section = ranksSection
	)
	default boolean pmCheckerHighlight()
	{
		return false;
	}

	@ConfigItem(
			keyName = "pmCheckerColor",
			name = "PM Highlight Color",
			description = "Color to highlight online friends in the Friends Chat",
			position = 6,
			section = ranksSection
	)
	default Color pmCheckerColor()
	{
		return Color.YELLOW;
	}

	@ConfigItem(
			keyName = "enableBanList",
			name = "Enable Ban List Highlight",
			description = "Highlights players in the Friends Chat who are on a remote ban list",
			warning = "Enabling this sends your IP address to whatever server hosts your ban list URL — not controlled or verified by RuneLite developers",
			position = 7,
			section = ranksSection
	)
	default boolean enableBanList()
	{
		return false;
	}

	@ConfigItem(
			keyName = "banListUrl",
			name = "Ban List URL",
			description = "Raw URL to a plain text file containing banned names (one per line)",
			position = 8,
			section = ranksSection
	)
	default String banListUrl()
	{
		return "";
	}

	@ConfigItem(
			keyName = "banListColor",
			name = "Ban List Color",
			description = "Color to highlight banned players in the Friends Chat",
			position = 9,
			section = ranksSection
	)
	default Color banListColor()
	{
		return Color.RED;
	}

	@ConfigItem(
			keyName = "banListNotification",
			name = "Ban List Alerts",
			description = "Send a notification when a banned player joins the Friends Chat",
			position = 10,
			section = ranksSection
	)
	default Notification banListNotification()
	{
		return Notification.OFF;
	}

	@ConfigItem(
			keyName = "banListUpdateMessage",
			name = "Ban List Update Message",
			description = "Show the \"Successfully loaded N banned players\" chat message on startup and every 30-minute refresh. "
					+ "::zgsync always shows the result.",
			position = 11,
			section = ranksSection
	)
	default boolean banListUpdateMessage()
	{
		return true;
	}

	@ConfigItem(
			keyName = "leftClickAddRemove",
			name = "Left Click Add/Remove",
			description = "<html>In the Friends Chat member list, moves <b>Add Friend</b> / <b>Delete</b> to the default left-click action "
					+ "and pushes <b>Kick</b> down to right-click only.<br><br>"
					+ "Lets you left-click a name to add them as a friend, then left-click again to remove them once the color updates — "
					+ "without needing a separate menu-swap plugin. Kick is never removed, just no longer the default click.</html>",
			position = 12,
			section = ranksSection
	)
	default boolean leftClickAddRemove()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// ZG RANKS GUIDE
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "ZG Ranks Guide",
			description = "Explanation of every option in ZG Ranks Settings",
			position = 7,
			closedByDefault = true
	)
	String ranksGuideSection = "ranksGuideSection";

	@ConfigItem(
			keyName = "guideRanks",
			name = "<html><body width='170'>"
					+ "<font color='#87CEEB'><b>── Rank Commands ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "<font color='#FFB347'>!zgreset r/b ##</font><br>"
					+ "Broadcasts a targeted reset to all plugin users in the FC. Only fires if you are Captain or above. 15-second cooldown prevents accidental spam.<br><br>"
					+ "Supports multiple args:<br>"
					+ "<font color='#FFB347'>!zgreset r2 b3</font> <br>or<br> <font color='#FFB347'>!zgreset r34</font><br><br>"
					+ "<font color='#FFB347'>::zgsync</font><br>"
					+ "Force-refreshes the ban list immediately from the configured URL.<br><br>"
					+ "The plugin automatically refreshes the list every <b>30 minutes</b> on its own — you only need this command when you have just made a change to the AKL.<br><br>"
					+ "A <b>5-minute cooldown</b> is enforced to prevent API spam. If you run ::zgsync too soon it will tell you how many seconds remain.<br><br>"
					+ "<font color='#FF6666'>Only run ::zgsync after waiting at least 5 minutes following any addition or removal from the AKL, to ensure the updated list has propagated before fetching.</font><br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── ZG Ranks Options ──</b></font><br><br>"
					+ "<font color='#A0A0A0'>"
					+ "<font color='#FFB347'>Rule Break Alert (Notification)</font><br>"
					+ "Sends a RuneLite notification when a call rule is broken, e.g. exceeding 3 calls before 12:00, calling out of order, or trying to call for both teams in the same game. A player's first call locks them to that team — the plugin has no way of knowing their actual in-game team.<br><br>"
					+ "<font color='#FFB347'>Ban List URL</font><br>"
					+ "Raw URL to a plain-text file of banned names, one per line. Leave blank to disable.<br><br>"
					+ "<font color='#FFB347'>Ban List Update Message</font><br>"
					+ "Turn off to hide the \"Successfully loaded N banned players\" chat message on startup and every 30-minute refresh. Failure messages and ::zgsync results still show.<br><br>"
					+ "</font></body></html>",
			description = "",
			position = 0,
			section = ranksGuideSection
	)
	default boolean guideRanks()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// RULES GUIDE
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "Rules Guide",
			description = "Call rules, dumping rules, and how to frag",
			position = 1,
			closedByDefault = true
	)
	String rulesGuideSection = "rulesGuideSection";

	// Acts as a button: ticking it opens the ZG Rules window, then the plugin unticks it again
	@ConfigItem(
			keyName = "openRulesWindow",
			name = "Open ZG Rules",
			description = "Tick to open the ZG Rules window in game. It unticks itself straight away. "
					+ "You need to be logged in to see the window.",
			position = -4,
			section = rulesGuideSection
	)
	default boolean openRulesWindow()
	{
		return false;
	}

	@ConfigItem(
			keyName = "rulesLanguage",
			name = "ZG Rules Language",
			description = "Language of the ZG Rules window (right-click the overlay → ZG Rules, or the side panel button). "
					+ "You can also change it with the language button in the window itself.",
			position = -3,
			section = rulesGuideSection
	)
	default RulesLanguage rulesLanguage()
	{
		return RulesLanguage.ENGLISH;
	}

	@Range(min = 30, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
			keyName = "rulesOpacity",
			name = "ZG Rules Opacity",
			description = "How solid the ZG Rules window's background is. Lower it to see the game through the window; "
					+ "the text always stays fully visible.",
			position = -2,
			section = rulesGuideSection
	)
	default int rulesOpacity()
	{
		return 100;
	}

	@ConfigItem(
			keyName = "showRulesHint",
			name = "ZG Rules Hint",
			description = "Each time you start the client, the first time you're in the Zealgains FC a chat message "
					+ "tells you where the ZG rules are (::zgrules, the overlay's right-click menu, or the side panel). "
					+ "Turn off to hide it.",
			position = -1,
			section = rulesGuideSection
	)
	default boolean showRulesHint()
	{
		return true;
	}

	@ConfigItem(
			keyName = "guideRules",
			name = "<html><body width='170'>"
					+ "<font color='#A0A0A0'>For all rules / Methods Please ask a Star Rank<br></font><br>"
					+ "<font color='#87CEEB'><b>── Call Rules ──</b></font><br>"
					+ "<font color='#A0A0A0'>"
					+ "Calls are in order — each slot requires the previous to be filled first.<br><br>"
					+ "Calling b2 before b1 is <b>invalid</b> and will be rejected.<br><br>"
					+ "Call order does NOT signify dump order.<br><br>"
					+ "Max 3 calls before 12:00 on the timer.<br><br>"
					+ "Each player may only call for one team per game — first call locks your team.<br><br>"
					+ "B5 is valid only after 12:00 and only if R5 is unclaimed. Same-tick tie: R5 wins.<br><br>"
					+ "First to mid gets dump priority, unless someone else has more calls.<br><br>"
					+ "In case of disputes, the highest Star+ rank makes the call.<br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── Dumping Rules ──</b></font><br>"
					+ "<font color='#A0A0A0'>"
					+ "<b>Capture the obelisk</b> before dumping — <b>do not</b> dump frags off-color.<br><br>"
					+ "Only dump when the enemy Avatar is at <b>100% HP and strength</b>.<br><br>"
					+ "<b>Do not</b> overdump — dumping the same kill as another fragger wastes it.<br><br>"
					+ "<b>Do not dump more kills than you called.</b><br><br>"
					+ "<b>Do not</b> dump the winning kill before <b>5:00</b> remaining.<br>"
					+ "With <b>40+ players</b> in the game, wait until <b>4:45</b> instead.<br><br>"
					+ "</font>"
					+ "<font color='#87CEEB'><b>── How to Frag ──</b></font><br>"
					+ "<font color='#A0A0A0'>"
					+ "<font color='#FF6666'>Watch 'How to Frag' by Gods Account on YouTube for a full visual walkthrough.</font><br>"
					+ "<i><font color='#FFB347'>You can skip this section if you watch the video above.</font></i><br><br>"
					+ "<font color='#FFB347'>Setup</font><br>"
					+ "Install the <b>Soul Wars</b> plugin by <b>Lucid Poro</b> from the Plugin Hub.<br><br>"
					+ "<font color='#FFB347'>Benefits of Fragging</font><br>"
					+ "Earn <b>max zeal</b> — 60 zeal on a win, 40 on a loss.<br>"
					+ "Help maintain consistency and continuity of games for the FC.<br>"
					+ "Earn a rank of <b>Corporal</b> or <b>Sergeant</b> in the Zeal-Gains chat.<br><br>"
					+ "<font color='#FFB347'>Calling your kills</font><br>"
					+ "At game start, call how many kills you want to cover. <b>Call order at the start matters</b> — dump order does not.<br><br>"
					+ "<font color='#FFB347'>Frag amounts</font><br>"
					+ "1 kill called &nbsp;→ <b>32 frags</b><br>"
					+ "2 kills called → <b>16 frags</b> each<br>"
					+ "3 kills called → <b>16 frags</b> each<br>"
					+ "<i>16 frags minimum per dump</i><br><br>"
					+ "<font color='#FFB347'>Blue Victory</font><br>"
					+ "If Red does not fill all 5 kills by <b>12:00</b>, Blue can win with <b>b5</b>.<br><br>"
					+ "<font color='#FFB347'>Correcting calls</font><br>"
					+ "If someone takes a slot you planned, move to the next open one. "
					+ "Example: you call r1r2, someone takes r1 first — change your call to r3. <i>your r2 will count so long as no other r2 happened prior to your call.</i><br><br>"
					+ "</font></body></html>",
			description = "",
			position = 0,
			section = rulesGuideSection
	)
	default boolean guideRules()
	{
		return false;
	}

	// ───────────────────────────────────
	// VALID CALLOUTS
	// ───────────────────────────────────

	@ConfigSection(
			name = "Valid Callouts",
			description = "Accepted call formats and frag runner sign-up",
			position = 2,
			closedByDefault = true
	)
	String validCalloutsSection = "validCalloutsSection";

	@ConfigItem(
			keyName = "guideValidCallouts",
			name = "<html><body width='170'>"
					+ "<font color='#87CEEB'><b>── Valid Callouts ──</b></font><br>"
					+ "<font color='#A0A0A0'>"
					+ "Your call must be the <b>start</b> of your message. Any of the formats below are recognised:<br><br>"
					+ "<font color='#FFB347'>Single kill</font><br>"
					+ "r1 &nbsp; r2 &nbsp; r3 &nbsp; r4 &nbsp; r5<br>"
					+ "b1 &nbsp; b2 &nbsp; b3 &nbsp; b4 &nbsp; b5*<br><br>"
					+ "<font color='#FFB347'>Multiple kills — compact</font><br>"
					+ "r12 &nbsp; r123 &nbsp; r1234 &nbsp; r12345<br>"
					+ "b12 &nbsp; b123 &nbsp; b1234<br><br>"
					+ "<font color='#FFB347'>Multiple kills — spaced</font><br>"
					+ "r1r2 &nbsp; r1r2r3 &nbsp; r1r2r3r4<br>"
					+ "b1b2 &nbsp; b1b2b3 &nbsp; b1b2b3b4<br><br>"
					+ "<font color='#FFB347'>Mixed spacing</font><br>"
					+ "r1 r2 r3 &nbsp; or &nbsp; r1 r2r3 etc.<br><br>"
					+ "<font color='#A0A0A0'>*b5 is only valid after 12:00 and only if R5 is unclaimed.</font><br><br>"
					+ "<font color='#A0A0A0'>Anything you type after your call is fine (e.g. <b>r1 ty</b>) — it's only rejected if it contains one of the flagged words below.</font><br><br>"
					+ "<font color='#FF6666'>Invalid examples</font><br>"
					+ "r2 (before r1 is claimed)<br>"
					+ "b2 (before b1 is claimed)<br>"
					+ "r1 b2 (mixed teams in one message)<br>"
					+ "who has r1 / need r2 / can i get r3 (call is not at the start of the message)<br>"
					+ "r1 taken / r2 still open? (starts with a call but the rest of the message contradicts it)<br>"
					+ "Flagged words anywhere after your call: ?, need, open, who, call, want, you, getting, go get, grab, grabbing, available, anyone got, free, someone, anybody, is there, can i, taken, unclaimed, uncalled, please, pls, plz, wasn't, was not."
					+ "</font><br><br>"
					+ "<font color='#87CEEB'><b>── Frag Runners ──</b></font><br>"
					+ "<font color='#A0A0A0'>"
					+ "<font color='#FFB347'>Who they are</font><br>"
					+ "Frag Runners are lower-level players who can't efficiently cover a kill solo, but want to assist and earn max zeal (60 zeal on Red, 40 on Blue).<br><br>"
					+ "<font color='#FFB347'>What they do</font><br>"
					+ "Runners help deliver fragments to the obelisk for the main fragger covering their calls, and speed up middle obelisk captures to keep the game flowing.<br><br>"
					+ "<font color='#FFB347'>How to sign up</font><br>"
					+ "Call out in FC to signal you are a runner:<br>"
					+ "^r &nbsp;r^ &nbsp;&gt;r &nbsp;r&gt; — Red frag runner<br>"
					+ "^b &nbsp;b^ &nbsp;&gt;b &nbsp;b&gt; — Blue frag runner<br><br>"
					+ "<font color='#FFB347'>What to do in-game</font><br>"
					+ "Follow the taxi at the start for graveyard and middle captures.<br>"
					+ "After the enemy graveyard is captured, return to mid to receive frags and dump them.<br>"
					+ "In some cases you may be asked to meet the fragger at ghosts to collect frags.<br><br>"
					+ "<font color='#FFB347'>Important notes</font><br>"
					+ "Not every fragger uses runners — if no one opts in to use you, stay with the taxi.<br>"
					+ "After covering kills, stay in middle and help with captures to keep the game smooth.<br>"
					+ "All standard rules apply to runners as well.<br>"
					+ "Make sure <b>Accept Aid</b> is turned ON. If you are an iron, let the fragger know so they can kill the souls and leave fragments on the ground for you to pick up.<br><br>"
					+ "Runners appear at the bottom of the overlay when signed up."
					+ "</font></body></html>",
			description = "",
			position = 0,
			section = validCalloutsSection
	)
	default boolean guideValidCallouts()
	{
		return false;
	}

	// ─────────────────────────────────────────────
	// ALERT COLORS
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "Color Options",
			description = "Customize colors for alerts, overlays, and summaries — all support opacity",
			position = 5,
			closedByDefault = true
	)
	String alertColorsSection = "alertColorsSection";

	// ── Alert Colors ──

	@Alpha
	@ConfigItem(
			keyName = "alertCallColor",
			name = "Rule Break Alert",
			description = "Color of rule-break alerts (bad calls, cross-world calls, disconnect notices)",
			position = 0,
			section = alertColorsSection
	)
	default Color alertCallColor()
	{
		return new Color(0xFF, 0x00, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "alertBanColor",
			name = "Ban List Alert",
			description = "Color of the chat message when a banned player is detected",
			position = 1,
			section = alertColorsSection
	)
	default Color alertBanColor()
	{
		return new Color(0xFF, 0x00, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "avatarAlertColor",
			name = "Avatar Alert",
			description = "Color of avatar-ready dump messages and the 4:45 warning",
			position = 2,
			section = alertColorsSection
	)
	default Color avatarAlertColor()
	{
		return new Color(0x66, 0x00, 0xCC, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "summaryHeaderColor",
			name = "Summary Header",
			description = "Color of the === Zealgains: Game Summary === header line",
			position = 3,
			section = alertColorsSection
	)
	default Color summaryHeaderColor()
	{
		return new Color(0x66, 0x00, 0xCC, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "summaryRedColor",
			name = "Summary Red Calls",
			description = "Color of the Red Calls line in the end-of-game summary",
			position = 4,
			section = alertColorsSection
	)
	default Color summaryRedColor()
	{
		return new Color(0xCC, 0x22, 0x22, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "summaryBlueColor",
			name = "Summary Blue Calls",
			description = "Color of the Blue Calls line in the end-of-game summary",
			position = 5,
			section = alertColorsSection
	)
	default Color summaryBlueColor()
	{
		return new Color(0x22, 0x77, 0xCC, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "summaryScoreColor",
			name = "Summary Score",
			description = "Color of the Final Score / Time remaining line in the end-of-game summary",
			position = 6,
			section = alertColorsSection
	)
	default Color summaryScoreColor()
	{
		return new Color(0x66, 0x00, 0xCC, 0xFF);
	}

	// ── Overlay Colors ──

	@Alpha
	@ConfigItem(
			keyName = "overlayRedColor",
			name = "Overlay Red Team",
			description = "Color of the Red Team label and red runner names in the overlay",
			position = 7,
			section = alertColorsSection
	)
	default Color overlayRedColor()
	{
		return new Color(0xFF, 0x00, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayBlueColor",
			name = "Overlay Blue Team",
			description = "Color of the Blue Team label and blue runner names in the overlay",
			position = 8,
			section = alertColorsSection
	)
	default Color overlayBlueColor()
	{
		return new Color(0x00, 0xFF, 0xFF, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayRunnersColor",
			name = "Overlay Runners",
			description = "Color of the Runners section header in the overlay",
			position = 9,
			section = alertColorsSection
	)
	default Color overlayRunnersColor()
	{
		return new Color(0xFF, 0x80, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayTimerColor",
			name = "Overlay Timer",
			description = "Color of the live game timer in the overlay",
			position = 10,
			section = alertColorsSection
	)
	default Color overlayTimerColor()
	{
		return new Color(0xFF, 0xFF, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayScoreColor",
			name = "Overlay Score",
			description = "Color of the kill score display in the overlay",
			position = 11,
			section = alertColorsSection
	)
	default Color overlayScoreColor()
	{
		return new Color(0xFF, 0xFF, 0xFF, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayLobbyCountColor",
			name = "Overlay Players Count",
			description = "Color of the 'Players: ##' line shown during a game and the 'Lobby: ##' line shown in the lobby (Developer Options)",
			position = 12,
			section = alertColorsSection
	)
	default Color overlayLobbyCountColor()
	{
		return new Color(0xAA, 0xAA, 0xAA, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayBackgroundColor",
			name = "Overlay Background",
			description = "Background color and opacity of the overlay panel",
			position = 13,
			section = alertColorsSection
	)
	default Color overlayBackgroundColor()
	{
		return new Color(0x1A, 0x1A, 0x1A, 0x1A);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayCallLabelColor",
			name = "Overlay Call Label",
			description = "Color of the 'Call 1', 'Call 2' etc. labels in the overlay",
			position = 14,
			section = alertColorsSection
	)
	default Color overlayCallLabelColor()
	{
		return new Color(0xFF, 0xFF, 0xFF, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "overlayCallNameColor",
			name = "Overlay Caller Name",
			description = "Color of the player name shown next to each call slot",
			position = 15,
			section = alertColorsSection
	)
	default Color overlayCallNameColor()
	{
		return new Color(0xFF, 0xFF, 0xFF, 0xFF);
	}

	@Range(min = 0, max = 100)
	@ConfigItem(
			keyName = "overlayOpacity",
			name = "Overlay Global Opacity %",
			description = "Scales the opacity of every overlay element at once. 100 = fully opaque, 0 = invisible.",
			position = 16,
			section = alertColorsSection
	)
	default int overlayOpacity()
	{
		return 100;
	}

	@Alpha
	@ConfigItem(
			keyName = "avatarRespawnTimerColor",
			name = "Avatar Respawn Timer",
			description = "Color of the avatar respawn countdown shown over the Soul Obelisk",
			position = 17,
			section = alertColorsSection
	)
	default Color avatarRespawnTimerColor()
	{
		return new Color(0x00, 0xFF, 0xFF, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "timeAlertColor",
			name = "Alert at Time",
			description = "Color of the Alert at Time chat message",
			position = 18,
			section = alertColorsSection
	)
	default Color timeAlertColor()
	{
		return new Color(0xFF, 0xFF, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "activityWarningColor",
			name = "Activity Warning",
			description = "Color of the Activity Warning chat message",
			position = 19,
			section = alertColorsSection
	)
	default Color activityWarningColor()
	{
		return new Color(0xFF, 0xFF, 0x00, 0xFF);
	}

	@Alpha
	@ConfigItem(
			keyName = "activityWarningFlashColor",
			name = "Activity Warning Flash",
			description = "Color of the screen flash when the Activity Warning fires — lower the opacity to make it more see-through",
			position = 20,
			section = alertColorsSection
	)
	default Color activityWarningFlashColor()
	{
		return new Color(0xFF, 0x00, 0x00, 0x46);
	}

	// ─────────────────────────────────────────────
	// DEVELOPER OPTIONS
	// ─────────────────────────────────────────────

	@ConfigSection(
			name = "Developer Options",
			description = "Advanced overrides — not needed for normal use",
			position = 10,
			closedByDefault = true
	)
	String devSection = "devSection";

	@ConfigItem(
			keyName = "enableCallsOutsideGame",
			name = "Enable Calls Outside Game",
			description = "<html>When <b>on</b>, the plugin processes FC calls even when you are not inside a Soul Wars game. "
					+ "Useful for testing the overlay and call logic outside of a live game.<br><br>"
					+ "Time-based rules (12:00 cap, B5 gate) treat the timer as 0:00 while outside a game.</html>",
			position = 0,
			section = devSection
	)
	default boolean enableCallsOutsideGame()
	{
		return false;
	}

	@ConfigItem(
			keyName = "skipFragmentCheck",
			name = "Skip Fragment Count Check",
			description = "<html>When <b>on</b>, dump notifications fire even if you have fewer than 16 Soul Fragments in your inventory.<br><br>"
					+ "By default the plugin suppresses alerts when you do not have enough fragments to cover a dump (minimum 16). "
					+ "Enable this to always receive dump notifications regardless of inventory.</html>",
			position = 1,
			section = devSection
	)
	default boolean skipFragmentCheck()
	{
		return false;
	}

	@ConfigItem(
			keyName = "highlightObelisk",
			name = "Do Not Dump Warning",
			description = "<html><b>Smart obelisk warning</b> — highlights the Soul Obelisk in red and shows <b>DO NOT DUMP</b> over it when dumping would be wasted.<br><br>"
					+ "Triggers automatically in four situations:<br>"
					+ "• Obelisk is <b>white</b> (uncontrolled) — fragments go nowhere<br>"
					+ "• Obelisk is the <b>wrong color</b> for your team<br>"
					+ "• Obelisk is your team's color but the <b>avatar isn't at full HP+strength</b><br>"
					+ "• You are <b>in the game without a specific kill call</b><br><br>"
					+ "Who sees it is controlled by <b>Dump Warning Visibility</b>.<br><br>"
					+ "Pair with <b>Prevent Dumps When Not Ready</b> to also move Sacrifice off left-click.</html>",
			position = 13,
			section = generalSection
	)
	default boolean highlightObelisk()
	{
		return true;
	}

	@ConfigItem(
			keyName = "preventOffColorDumps",
			name = "Prevent Dumps When Not Ready",
			description = "<html>Deprioritizes <b>Sacrifice-Fragments</b> on the Soul Obelisk when dumping would be wasted — "
					+ "making <b>Walk Here</b> the default left-click. Right-click Sacrifice still works.<br><br>"
					+ "Fires in the same four situations as the <b>Do Not Dump Warning</b>.</html>",
			position = 14,
			section = generalSection
	)
	default boolean preventOffColorDumps()
	{
		return true;
	}

	@ConfigItem(
			keyName = "dumpOverlayFilter",
			name = "Dump Warning Visibility",
			description = "<html><b>Always</b> (default) — the DO NOT DUMP overlay and dump prevention apply to everyone in the game, "
					+ "including spectators and players with no calls.<br><br>"
					+ "<b>Smart Filter</b> — only active when the plugin can detect you are actively playing (Soul Wars team, cape, or call history). "
					+ "Spectators will not see the warning or have their Sacrifice deprioritized.</html>",
			position = 15,
			section = generalSection
	)
	default DumpOverlayFilter dumpOverlayFilter()
	{
		return DumpOverlayFilter.ALWAYS;
	}

	@ConfigItem(
			keyName = "showAvatarRespawnTimer",
			name = "Avatar Respawn Timer",
			description = "<html>Shows a countdown over the Soul Obelisk until the avatar your team is fragging respawns "
					+ "(<b>20s</b> after it dies). Blue team only sees the Red avatar's timer, Red team only sees the Blue avatar's.<br><br>"
					+ "Only shown to players with an active kill call or runner signup.<br><br>"
					+ "Color is configurable under <b>Color Options → Avatar Respawn Timer</b>.</html>",
			position = 16,
			section = generalSection
	)
	default boolean showAvatarRespawnTimer()
	{
		return true;
	}

	@ConfigItem(
			keyName = "timeAlerts",
			name = "Alert at Time",
			description = "<html>Sends a chat alert when the in-game timer (time left) reaches the time(s) you enter, e.g. <b>12:50</b>.<br><br>"
					+ "Separate multiple times with commas: <b>12:50, 5:30</b>. Leave empty to turn off.<br><br>"
					+ "Notification is controlled separately by <b>Alert at Time (Notification)</b> below.</html>",
			position = 17,
			section = generalSection
	)
	default String timeAlerts()
	{
		return "";
	}

	@ConfigItem(
			keyName = "timeAlertNotification",
			name = "Alert at Time (Notification)",
			description = "<html>Sends a RuneLite popup or sound notification when an <b>Alert at Time</b> fires.</html>",
			position = 18,
			section = generalSection
	)
	default Notification timeAlertNotification()
	{
		return Notification.OFF;
	}

	@ConfigItem(
			keyName = "activityWarning",
			name = "Enable Activity Warning",
			description = "<html>Sends a chat alert when your Soul Wars activity bar drops to the <b>Activity Warning %</b> below, "
					+ "so you can do something before you are kicked for inactivity.<br><br>"
					+ "Notification and screen flash are controlled separately below.</html>",
			position = 19,
			section = generalSection
	)
	default boolean activityWarning()
	{
		return false;
	}

	@Range(min = 1, max = 100)
	@ConfigItem(
			keyName = "activityWarningThreshold",
			name = "Activity Warning %",
			description = "<html>The activity bar percent at which the <b>Activity Warning</b> fires.</html>",
			position = 20,
			section = generalSection
	)
	default int activityWarningThreshold()
	{
		return 20;
	}

	@ConfigItem(
			keyName = "activityWarningNotification",
			name = "Activity Warning (Notification)",
			description = "<html>Sends a RuneLite popup or sound notification when the <b>Activity Warning</b> fires.</html>",
			position = 21,
			section = generalSection
	)
	default Notification activityWarningNotification()
	{
		return Notification.OFF;
	}

	@ConfigItem(
			keyName = "activityWarningFlash",
			name = "Activity Warning (Flash Screen)",
			description = "<html>Flashes the game screen when the <b>Activity Warning</b> fires — works even while RuneLite is focused.<br><br>"
					+ "<b>Until interaction</b> keeps flashing until you move the mouse or press a key.<br><br>"
					+ "Flash color is configurable under <b>Color Options → Activity Warning Flash</b>.</html>",
			position = 22,
			section = generalSection
	)
	default ActivityFlash activityWarningFlash()
	{
		return ActivityFlash.FLASH_UNTIL_CANCELLED;
	}

	@ConfigItem(
			keyName = "dumpAlertMode",
			name = "Dump Alert Team Filter",
			description = "<html><b>Auto</b> (default) — only alerts for the avatar your team should dump, based on your detected team.<br><br>"
					+ "<b>All</b> — alerts fire for both avatars regardless of which team you are on. "
					+ "Enable only if you need to monitor both avatars at once — you'll be asked to confirm.</html>",
			position = 2,
			section = devSection
	)
	default DumpAlertMode dumpAlertMode()
	{
		return DumpAlertMode.AUTO;
	}

	@ConfigItem(
			keyName = "alwaysShowDumpOverlay",
			name = "Always Show Dump Overlay",
			description = "<html>When <b>on</b>, the <b>DO NOT DUMP</b> obelisk overlay and dump prevention apply even while "
					+ "<b>Dump Warning Visibility</b> is set to <b>Smart Filter</b> and the plugin can't detect you are playing.</html>",
			position = 3,
			section = devSection
	)
	default boolean alwaysShowDumpOverlay()
	{
		return false;
	}

	@ConfigItem(
			keyName = "showLobbyCount",
			name = "Show Lobby Player Count",
			description = "<html>Shows the number of players in the lobby on the overlay.<br><br>"
					+ "Updates live while waiting for a game to start, then freezes at the game-start count for the duration of the game.<br><br>"
					+ "Color is configurable under <b>Color Options → Overlay Players Count</b>.</html>",
			position = 4,
			section = devSection
	)
	default boolean showLobbyCount()
	{
		return false;
	}

	@ConfigItem(
			keyName = "alwaysShowRespawnTimer",
			name = "Always Show Respawn Timer",
			description = "<html>When <b>on</b>, the <b>Avatar Respawn Timer</b> over the obelisk shows even if you have no active kill call or runner signup.<br><br>"
					+ "Still only shows the timer for your own team's target avatar, and still requires <b>Avatar Respawn Timer</b> to be on.</html>",
			position = 5,
			section = devSection
	)
	default boolean alwaysShowRespawnTimer()
	{
		return false;
	}
}
