package com.zealgains;

import com.google.inject.Provides;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.FriendsChatManager;
import net.runelite.api.FriendsChatMember;
import net.runelite.api.FriendsChatRank;
import net.runelite.api.GameObject;
import net.runelite.api.GameState;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.InventoryID;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.Player;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.events.GameObjectDespawned;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.CommandExecuted;
import net.runelite.api.events.FriendsChatSync;
import net.runelite.api.events.FriendsChatMemberJoined;
import net.runelite.api.events.FriendsChatMemberLeft;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.Notifier;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.FlashNotification;
import net.runelite.client.config.Notification;
import net.runelite.client.config.NotificationSound;
import net.runelite.client.config.RequestFocusType;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@PluginDescriptor(
		name = "Zealgains",
		description = "Tracks Red/Blue kill calls in Friends Chat"
)
public class ZealgainsPlugin extends Plugin
{
	@Inject
	private Client client;

	@Inject
	private ZealgainsConfig config;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ZealgainsOverlay overlay;

	@Inject
	private ZealgainsObeliskOverlay obeliskOverlay;

	@Inject
	private Notifier notifier;

	@Inject
	private ClientThread clientThread;

	@Inject
	private OkHttpClient httpClient;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private ConfigManager configManager;

	@Inject
	private EventBus eventBus;

	@Inject
	private ChatMessageManager chatMessageManager;

	// Kick Log (merged in from the Kick History plugin); has its own event handlers, registered while we run
	@Inject
	private ZealgainsKickLog kickLog;

	// Set once the "where are the rules" hint has been shown in the Zealgains FC this client session
	// (not saved, so it shows again after the client is restarted)
	private boolean rulesHintShownThisSession;
	// How many game ticks (0.6 s each) after joining an FC to keep waiting for its owner name
	private static final int RULES_HINT_CHECK_TICKS = 10;
	private int rulesHintTicksLeft;

	// "ZG Rules" window, opened from the overlay's right-click menu
	@Inject
	private ZealgainsRulesWindow rulesWindow;

	@Inject
	private MouseManager mouseManager;

	@Inject
	private KeyManager keyManager;

	private ZealgainsPanel panel;
	private NavigationButton navButton;
	private ScheduledFuture<?> banListRefreshTask;

	// Kill tracking — only accessed on the client thread
	private final Map<Integer, String> redKills = new HashMap<>();
	private final Map<Integer, String> blueKills = new HashMap<>();

	// Runner tracking (^r / ^b callouts)
	private final Set<String> redRunners = new LinkedHashSet<>();
	private final Set<String> blueRunners = new LinkedHashSet<>();

	// Thread-safe set populated from OkHttp thread
	private final Set<String> bannedPlayers = ConcurrentHashMap.newKeySet();

	private int kill5Tick = -1;
	private int cachedMajorityWorld = -1;
	private final Set<String> disconnectAlerted = new LinkedHashSet<>();

	// Soul Obelisk game object IDs (uncontrolled / blue-controlled / red-controlled)
	private static final int OBELISK_ID_NONE = 40449;
	private static final int OBELISK_ID_BLUE = 40450;
	private static final int OBELISK_ID_RED  = 40451;
	private static final int CAPE_ID_BLUE    = 25208;
	private static final int CAPE_ID_RED     = 25207;

	private GameObject trackedObelisk  = null;
	private boolean obeliskWarnActive  = false;
	// "r" = red team, "b" = blue team, null = unknown; set by varbit 3815 (1=blue, 2=red)
	private String varbitTeam = null;

	// Avatar dump tracking
	private static final int SOUL_FRAGMENT_ITEM_ID = 25201;
	private int maxBlueHealth = 0, maxBlueStrength = 0;
	private int maxRedHealth = 0, maxRedStrength = 0;
	private boolean blueAvatarDumpAlerted = false, redAvatarDumpAlerted = false;
	private boolean blueEarlyDumpWarned = false, redEarlyDumpWarned = false;
	private boolean kill5PreWarnedEarly = false, kill5PreWarnedLate = false;

	// Avatar respawn timer — an avatar respawns 20s after it dies. Death is detected from its HP
	// widget reading 0 or unreadable (it reads -1 while despawned) for 2 consecutive ticks, which filters
	// out one-tick widget hiccups; the start time is backdated by the 1 extra tick of debounce.
	// Only armed once a valid HP reading has been seen this game, so the widgets being unreadable
	// before the game UI loads never looks like a death. Cleared by the "has returned!" message
	// or by a valid HP reading coming back.
	private static final long AVATAR_RESPAWN_MS = 20_000L;
	// Stop showing a timer that never got cleared (e.g. missed the return message) after this long
	private static final long AVATAR_RESPAWN_STALE_MS = AVATAR_RESPAWN_MS + 10_000L;
	private boolean blueAvatarSeenAlive = false, redAvatarSeenAlive = false;
	private int blueAvatarMissingTicks = 0, redAvatarMissingTicks = 0;
	private long blueAvatarDeathMillis = -1, redAvatarDeathMillis = -1;

	// End-of-game summary tracking
	private int lastGameRedScore = 0;
	private int lastGameBlueScore = 0;
	private int lastKnownGameSeconds = -1;
	// Timer value from the previous in-game tick, used by checkTimeAlerts() to detect the countdown crossing a target
	private int prevTimeAlertSeconds = -1;
	// Game timer widget visible last tick — lets onGameTick tell the side panel when a game is over
	private boolean gameTimerWasShowing = false;

	// Lobby size — tracked live from widget 434.6, frozen when lobby timer hits 0
	private int lobbyPlayerCount = 0;
	private boolean lobbyCountSet = false;
	private int prevLobbyTimerSeconds = -1;

	// Time the last ban list request was actually sent — shared 5-minute gate for ::zgsync and automatic refreshes
	private long lastBanListFetch = 0;
	private static final long BAN_LIST_COOLDOWN_MS = 5 * 60 * 1000L;
	// The ban list only refreshes while logged in. Startup, the 30-min timer and a config change made while
	// logged out set this; onGameTick (which only runs while logged in) sends it once the 5-minute gate has
	// passed, so logging out/in or hopping repeatedly can't fetch more than once per 5 minutes. Posting the
	// result to chat on the login screen also made core LootTrackerPlugin.onChatMessage throw a NullPointerException.
	// Set from the executor thread by the 30-min timer.
	private volatile boolean banListFetchPending = false;
	private long lastBroadcastReset = 0;
	// Tracks the local player's Soul Wars team; resets to 0 on any exit (idle-kick, normal end, lobby)
	private static final int VARBIT_SOUL_WARS_TEAM = 3815;
	// Activity bar: 0 (idle-kicked) to 800 (full). Same varbit/scale the Soul Wars Plugin Hub plugin uses.
	private static final int VARBIT_SOUL_WARS_ACTIVITY = 9794;
	private static final int ACTIVITY_MAX = 800;
	// True once the Activity Warning has fired; re-arms when the bar climbs back above the threshold
	private boolean activityWarned = false;

	// Matches the leading call-shaped prefix of a token — used to walk the leading run of tokens
	// in a message rather than searching for calls anywhere in the sentence (see onChatMessage).
	// Group 2 requires every embedded letter (for compact chains like "r1r2r3") to be (a) the
	// SAME letter as the leading team via the \1 backreference, and (b) immediately followed by
	// a slot digit. (a) rejects ambiguous team typos like "br1"/"rb2" — a different letter right
	// after the leading one with no team-confirming context is a typo, not a call for either team.
	// (b) rejects plain words like "bruv"/"bbq" (no digit follows the second letter at all).
	// Intentionally not full-token-anchored: garbage glued directly onto the call with no space
	// (e.g. "b12\", "b12q") still registers, with the glued-on leftover treated as remainder text.
	private final Pattern callTokenPattern = Pattern.compile("(?i)^([rb])((?:\\1?[1-5])+)");
	private final Pattern runnerPattern = Pattern.compile("(?i)^(?:[>^]([rb])|([rb])[>^])");

	// Words/phrases that disqualify a message's remainder (the text after the leading call token
	// run — see onChatMessage) from being treated as a real call claim, e.g. "r1 taken by someone
	// else" describes state rather than claiming the slot. Plain substring match, same as before
	// this was pulled out of one long OR-chain — just easier to scan and extend.
	private static final String[] CALL_REMAINDER_BLOCKLIST = {
			"?", "need", "open", "who", "call", "want", "you", "getting", "go get", "grab",
			"grabbing", "available", "anyone got", "free", "someone", "anybody", "is there",
			"can i", "taken", "unclaimed", "uncalled", "please", "pls", "plz", "wasn't", "was not"
	};

	// Getters for overlay and panel
	public Map<Integer, String> getRedKills() { return redKills; }
	public Map<Integer, String> getBlueKills() { return blueKills; }
	public Set<String> getRedRunners() { return redRunners; }
	public Set<String> getBlueRunners() { return blueRunners; }
	public int getRedScore() { return lastGameRedScore; }
	public int getBlueScore() { return lastGameBlueScore; }
	public boolean isObeliskWarnActive() { return obeliskWarnActive; }
	public GameObject getTrackedObelisk() { return trackedObelisk; }
	public int getLobbyPlayerCount() { return lobbyPlayerCount; }
	public int getFragCount() { return getFragmentCount(); }

	// Seconds until the avatar the local player's team kills respawns (blue team → red avatar,
	// red team → blue avatar), or -1 when the timer shouldn't be shown. Only shown to players with
	// an active kill/runner call, unless the Always Show Respawn Timer dev option is on.
	public int getVisibleRespawnSeconds()
	{
		if (!config.enableFragging() || !config.showAvatarRespawnTimer()) return -1;
		String localTeam = getLocalTeam();
		if (localTeam == null) return -1;
		if (!hasLocalCall() && !config.alwaysShowRespawnTimer()) return -1;

		long deathMillis = "b".equals(localTeam) ? redAvatarDeathMillis : blueAvatarDeathMillis;
		if (deathMillis < 0) return -1;
		long elapsed = System.currentTimeMillis() - deathMillis;
		if (elapsed > AVATAR_RESPAWN_STALE_MS) return -1;
		long remainingMs = Math.max(0, AVATAR_RESPAWN_MS - elapsed);
		return (int) ((remainingMs + 999) / 1000);
	}

	public boolean hasLocalCall()
	{
		if (client.getLocalPlayer() == null) return false;
		String std = Text.standardize(client.getLocalPlayer().getName());
		for (String v : redKills.values())  if (Text.standardize(v).equals(std)) return true;
		for (String v : blueKills.values()) if (Text.standardize(v).equals(std)) return true;
		for (String v : redRunners)         if (Text.standardize(v).equals(std)) return true;
		for (String v : blueRunners)        if (Text.standardize(v).equals(std)) return true;
		return false;
	}

	// Returns true when the local player is actively participating in a Soul Wars game.
	// Side panel "ZG Rules" button; safe from the Swing thread
	void openRulesWindow()
	{
		rulesWindow.open();
	}

	// Delegates to getLocalTeam() which checks varbit, equipped cape, and call history.
	public boolean isLocalPlayerInGame()
	{
		return getLocalTeam() != null;
	}

	@Override
	protected void startUp() throws Exception
	{
		panel = new ZealgainsPanel(this, config);

		final BufferedImage icon = ImageUtil.loadImageResource(getClass(), "/icon.png");
		navButton = NavigationButton.builder()
				.tooltip("Zealgains")
				.icon(icon)
				.priority(5)
				.panel(panel)
				.build();

		if (config.displayMode() != ZealgainsConfig.DisplayMode.OVERLAY)
		{
			clientToolbar.addNavigation(navButton);
		}

		overlayManager.add(overlay);
		overlayManager.add(obeliskOverlay);
		overlayManager.add(rulesWindow);
		// Appended (not inserted first) so Stretched Mode translates the coordinates before the window sees them
		mouseManager.registerMouseListener(rulesWindow.mouseListener);
		mouseManager.registerMouseWheelListener(rulesWindow.wheelListener);
		keyManager.registerKeyListener(rulesWindow.keyListener);
		// startUp/shutDown run on the Swing thread, and resetKills() reads the game timer widget. During a game
		// that throws off the client thread, which made RuneLite abandon the start and leave the plugin dead.
		clientThread.invokeLater(this::resetKills);

		banListFetchPending = true;

		banListRefreshTask = executor.scheduleAtFixedRate(() -> banListFetchPending = true, 30, 30, TimeUnit.MINUTES);

		kickLog.startUp();
		eventBus.register(kickLog);
	}

	@Override
	protected void shutDown() throws Exception
	{
		eventBus.unregister(kickLog);
		kickLog.shutDown();

		if (banListRefreshTask != null)
		{
			banListRefreshTask.cancel(false);
			banListRefreshTask = null;
		}
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(overlay);
		overlayManager.remove(obeliskOverlay);
		mouseManager.unregisterMouseListener(rulesWindow.mouseListener);
		mouseManager.unregisterMouseWheelListener(rulesWindow.wheelListener);
		keyManager.unregisterKeyListener(rulesWindow.keyListener);
		rulesWindow.close();
		overlayManager.remove(rulesWindow);
		clientThread.invokeLater(this::resetKills);
		bannedPlayers.clear();
		banListFetchPending = false;
		// The list was just emptied, so the startup fetch on the next start mustn't wait for the cooldown
		lastBanListFetch = 0;
		cachedMajorityWorld = -1;
	}

	// --- CONFIG CHANGE LISTENER ---

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!event.getGroup().equals("zealgains")) return;

		if (event.getKey().equals("displayMode"))
		{
			clientToolbar.removeNavigation(navButton);
			if (config.displayMode() != ZealgainsConfig.DisplayMode.OVERLAY)
			{
				clientToolbar.addNavigation(navButton);
			}
		}
		else if (event.getKey().equals("openRulesWindow") && "true".equals(event.getNewValue()))
		{
			// "Button" in the config: open the window, then untick the box so it can be clicked again
			rulesWindow.open();
			SwingUtilities.invokeLater(() ->
				configManager.setConfiguration("zealgains", "openRulesWindow", false));
		}
		else if (event.getKey().equals("banListUrl") || event.getKey().equals("enableBanList"))
		{
			clientThread.invokeLater(this::requestBanListRefresh);
		}
		else if (event.getKey().equals("dumpAlertMode") && "ALL".equals(event.getNewValue()))
		{
			SwingUtilities.invokeLater(() ->
			{
				int result = JOptionPane.showConfirmDialog(null,
					"<html><b>Dump Alert Team Filter — All</b><br><br>"
					+ "When set to All, avatar alerts fire for <b>both teams</b> regardless of which team you are on.<br><br>"
					+ "By default (Auto), alerts only fire for your enemy avatar, derived from your own call history.<br><br>"
					+ "This is a developer option — enable only if you need to monitor both avatars at once.<br><br>"
					+ "Set Dump Alert Team Filter to All?</html>",
					"Developer Option — Dump Alert Team Filter",
					JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE);
				if (result != JOptionPane.YES_OPTION)
				{
					configManager.setConfiguration("zealgains", "dumpAlertMode", ZealgainsConfig.DumpAlertMode.AUTO);
				}
			});
		}
		else if (event.getKey().equals("enableCallsOutsideGame") && "true".equals(event.getNewValue()))
		{
			SwingUtilities.invokeLater(() ->
			{
				int result = JOptionPane.showConfirmDialog(null,
					"<html><b>Enable Calls Outside Game</b><br><br>"
					+ "When enabled, the plugin tracks FC calls even when you are <b>not inside a Soul Wars game</b>.<br><br>"
					+ "Time-based rules (12:00 call cap, B5 gate) will treat the timer as <b>0:00</b> while outside a game, "
					+ "meaning all slots including B5 are available and the 3-call cap is lifted.<br><br>"
					+ "This is a developer/testing option — disable it before playing a real game.<br><br>"
					+ "Enable Calls Outside Game?</html>",
					"Developer Option — Enable Calls Outside Game",
					JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE);
				if (result != JOptionPane.YES_OPTION)
				{
					configManager.setConfiguration("zealgains", "enableCallsOutsideGame", false);
				}
			});
		}
		else if (event.getKey().equals("skipFragmentCheck") && "true".equals(event.getNewValue()))
		{
			SwingUtilities.invokeLater(() ->
			{
				int result = JOptionPane.showConfirmDialog(null,
					"<html><b>Skip Fragment Count Check</b><br><br>"
					+ "By default, dump notifications are suppressed when you have <b>fewer than 16 Soul Fragments</b> in your inventory — "
					+ "the minimum needed for a dump.<br><br>"
					+ "When enabled, dump notifications will fire <b>regardless of how many fragments you have</b>.<br><br>"
					+ "This is a developer/testing option — disable it for normal play.<br><br>"
					+ "Enable Skip Fragment Count Check?</html>",
					"Developer Option — Skip Fragment Count Check",
					JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE);
				if (result != JOptionPane.YES_OPTION)
				{
					configManager.setConfiguration("zealgains", "skipFragmentCheck", false);
				}
			});
		}
		else if (event.getKey().equals("alwaysShowDumpOverlay") && "true".equals(event.getNewValue()))
		{
			SwingUtilities.invokeLater(() ->
			{
				int result = JOptionPane.showConfirmDialog(null,
					"<html><b>Always Show Dump Overlay</b><br><br>"
					+ "By default the <b>DO NOT DUMP</b> obelisk overlay is hidden unless you have an active kill call, "
					+ "so runners and spectators do not see it.<br><br>"
					+ "When enabled, the overlay will show <b>regardless of whether you have a call</b>.<br><br>"
					+ "This is a developer/testing option — disable it for normal play.<br><br>"
					+ "Enable Always Show Dump Overlay?</html>",
					"Developer Option — Always Show Dump Overlay",
					JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE);
				if (result != JOptionPane.YES_OPTION)
				{
					configManager.setConfiguration("zealgains", "alwaysShowDumpOverlay", false);
				}
			});
		}
	}

	// --- FC EVENT LISTENERS ---

	@Subscribe
	public void onFriendsChatSync(FriendsChatSync event)
	{
		// Recompute on a full FC sync: joining, re-syncing, or leaving (isSync() == false)
		cachedMajorityWorld = getMajorityWorld(client.getFriendsChatManager());

		if (event.isSync())
		{
			// The owner name may not be filled in yet when this fires, so keep checking for a few ticks
			rulesHintTicksLeft = RULES_HINT_CHECK_TICKS;
		}
		else
		{
			rulesHintTicksLeft = 0;
		}
	}

	// Once per client session (if "ZG Rules Hint" is on): the first time the player is in the Zealgains FC
	// after the client starts, tell them where the rules are. Returns true when there's nothing left to check (shown, already shown,
	// or the owner is known and isn't Zealgains); false to try again next tick.
	private boolean maybeShowRulesHint()
	{
		if (rulesHintShownThisSession || !config.showRulesHint())
		{
			return true;
		}
		FriendsChatManager fcm = client.getFriendsChatManager();
		String owner = fcm == null ? null : fcm.getOwner();
		if (owner == null || owner.isEmpty())
		{
			return false;
		}
		// Owner name only ("zealgains" or "zeal gains"); the channel title can be changed, so it isn't trusted
		if (!isZealgainsFc(owner))
		{
			log.debug("Zealgains rules hint: FC owner '{}' is not Zealgains", owner);
			return true;
		}
		rulesHintShownThisSession = true;
		// NORMAL/HIGHLIGHT follow the player's chat colour settings, so it's readable on both the
		// transparent and the opaque chatbox. Plain ASCII punctuation only: the chat font has no arrow glyph.
		String hint = new ChatMessageBuilder()
				.append(ChatColorType.NORMAL)
				.append("Zealgains: the ZG rules are built into the plugin. Type ")
				.append(ChatColorType.HIGHLIGHT)
				.append("::zgrules")
				.append(ChatColorType.NORMAL)
				.append(", right-click the Zealgains overlay and pick ")
				.append(ChatColorType.HIGHLIGHT)
				.append("ZG Rules")
				.append(ChatColorType.NORMAL)
				.append(", or use the side panel button. English, Espa\u00F1ol, Fran\u00E7ais, Nederlands.")
				.build();
		chatMessageManager.queue(QueuedMessage.builder()
				.type(ChatMessageType.GAMEMESSAGE)
				.runeLiteFormattedMessage(hint)
				.build());
		log.debug("Zealgains rules hint shown (FC owner '{}')", owner);
		return true;
	}

	// "Zealgains" / "Zeal gains" / "Zeal Gains" / "Zeal_gains" (case, spaces, underscores, dashes and
	// no-break spaces ignored)
	private static boolean isZealgainsFc(String owner)
	{
		if (owner == null)
		{
			return false;
		}
		String clean = Text.removeTags(owner).replaceAll("[\\s_\\u00A0-]", "").toLowerCase();
		return clean.equals("zealgains");
	}

	@Subscribe
	public void onFriendsChatMemberJoined(FriendsChatMemberJoined event)
	{
		cachedMajorityWorld = getMajorityWorld(client.getFriendsChatManager());

		if (!config.enableBanList() || bannedPlayers.isEmpty()) return;
		String name = cleanOsrsName(event.getMember().getName());
		if (bannedPlayers.contains(name))
		{
			String displayName = Text.removeTags(event.getMember().getName());
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"<col=" + colorToHex(config.alertBanColor()) + ">Zealgains: \"" + displayName + "\" was found on the banlist</col>", null);
			notifier.notify(config.banListNotification(), "\"" + displayName + "\" was found on the banlist");
		}
	}

	@Subscribe
	public void onFriendsChatMemberLeft(FriendsChatMemberLeft event)
	{
		cachedMajorityWorld = getMajorityWorld(client.getFriendsChatManager());

		if (!isInSoulWarsGame()) return;

		String leavingName = Text.removeTags(event.getMember().getName());
		String leavingStd = Text.standardize(leavingName);

		boolean hasRedCalls = false;
		boolean hasBlueCalls = false;
		StringBuilder calls = new StringBuilder();
		for (Map.Entry<Integer, String> entry : redKills.entrySet())
		{
			if (Text.standardize(entry.getValue()).equals(leavingStd))
			{
				calls.append("R").append(entry.getKey()).append(" ");
				hasRedCalls = true;
			}
		}
		for (Map.Entry<Integer, String> entry : blueKills.entrySet())
		{
			if (Text.standardize(entry.getValue()).equals(leavingStd))
			{
				calls.append("B").append(entry.getKey()).append(" ");
				hasBlueCalls = true;
			}
		}

		if (calls.length() > 0 && disconnectAlerted.add(leavingStd))
		{
			String teamPrefix = hasRedCalls ? "Red team: " : "Blue team: ";
			sendAlert(teamPrefix + leavingName + " left the Friends Chat — had calls: " + calls.toString().trim());
		}
	}

	// --- DUMP REMINDER ---

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (rulesHintTicksLeft > 0)
		{
			rulesHintTicksLeft--;
			if (maybeShowRulesHint())
			{
				rulesHintTicksLeft = 0;
			}
		}

		if (banListFetchPending && System.currentTimeMillis() - lastBanListFetch >= BAN_LIST_COOLDOWN_MS)
		{
			banListFetchPending = false;
			fetchBanList(false);
		}

		int seconds = getGameTimeRemaining();

		// Lobby detection via widget 434.0 — independent of the game timer
		Widget lobbyRootW = client.getWidget(434, 0);
		boolean inLobby = lobbyRootW != null && !lobbyRootW.isHidden();

		if (inLobby)
		{
			// Track peak player count live from the lobby counter widget
			Widget countW = client.getWidget(434, 6);
			if (countW != null && !countW.isHidden() && countW.getText() != null)
			{
				String text = countW.getText().trim();
				int slash = text.indexOf('/');
				String numStr = slash >= 0 ? text.substring(0, slash).trim() : text;
				try
				{
					lobbyPlayerCount = Integer.parseInt(numStr);
				}
				catch (NumberFormatException ignored) {}
			}

			// Watch the lobby countdown (434.7): freeze count when it hits 0, detect left-behind via reset
			Widget timerW = client.getWidget(434, 7);
			if (timerW != null && !timerW.isHidden() && timerW.getText() != null)
			{
				int timerSecs = parseLobbyTimer(timerW.getText().trim());
				if (timerSecs >= 0)
				{
					if (!lobbyCountSet && timerSecs == 0)
					{
						// Timer hit 0 — game is starting, freeze the peak count
						lobbyCountSet = true;
					}
					else if (lobbyCountSet && prevLobbyTimerSeconds >= 0 && timerSecs > prevLobbyTimerSeconds + 15)
					{
						// Timer jumped up — we were left behind, a new game is forming; reset for next cycle
						lobbyPlayerCount = 0;
						lobbyCountSet = false;
					}
					prevLobbyTimerSeconds = timerSecs;
				}
			}
		}
		else
		{
			prevLobbyTimerSeconds = -1;
			// Fallback: if we entered the game without the timer hitting exactly 0, freeze whatever we have
			if (!lobbyCountSet && lobbyPlayerCount > 0) lobbyCountSet = true;
		}

		// The side panel only hears about the game through updateGameStatus(), and the end-of-game reset can
		// run while the timer is still on screen — so tell it once when the timer goes away.
		boolean timerShowing = seconds != -1;
		if (!timerShowing && gameTimerWasShowing && panel != null)
			panel.updateGameStatus(-1, 0, 0);
		// New game: drop any follow left over from a game that ended without a summary (e.g. Auto-Clear off)
		if (timerShowing && !gameTimerWasShowing)
			clearLastFollowed();
		gameTimerWasShowing = timerShowing;

		if (seconds == -1) return;

		// Capture live game state so the end-of-game summary has accurate final values
		lastKnownGameSeconds = seconds;
		Widget redScoreW = client.getWidget(375, 12);
		Widget blueScoreW = client.getWidget(375, 11);
		if (redScoreW != null && redScoreW.getText() != null)
			lastGameRedScore  = Math.max(0, parseWidgetValue(redScoreW.getText()));
		if (blueScoreW != null && blueScoreW.getText() != null)
			lastGameBlueScore = Math.max(0, parseWidgetValue(blueScoreW.getText()));

		if (panel != null)
			panel.updateGameStatus(config.showGameStatus() ? seconds : -1, lastGameRedScore, lastGameBlueScore);

		checkTimeAlerts(seconds);

		if (trackedObelisk == null)
		{
			scanForObelisk();
		}

		checkAvatarDump();
	}

	// --- VARBIT HANDLER ---

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarbitId() == VARBIT_SOUL_WARS_ACTIVITY)
		{
			checkActivityWarning(event.getValue());
			return;
		}
		if (event.getVarbitId() != VARBIT_SOUL_WARS_TEAM) return;
		switch (event.getValue())
		{
			case 1: varbitTeam = "b"; break; // assigned to blue team
			case 2: varbitTeam = "r"; break; // assigned to red team
			default:
				varbitTeam = null;
				if (config.autoClear())
				{
					finishGame();
				}
				break;
		}
	}

	// --- GAME STATE HANDLER ---

	// Logging out or hopping worlds mid-game does not reliably re-send VARBIT_SOUL_WARS_TEAM as 0 on
	// return (varbits are only pushed when the server has a reason to change them, and leaving the game
	// entirely isn't one) — so onVarbitChanged's auto-clear above can never fire for this case. Force a
	// clear directly off the client-state transition instead, so tracked calls don't survive into a game
	// the player is no longer part of.
	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() != GameState.LOGIN_SCREEN && event.getGameState() != GameState.HOPPING) return;

		// A follow from a game we left doesn't belong in the next game's summary
		clearLastFollowed();
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			// Overlays aren't drawn on the login screen; an open rules window would still catch clicks there
			rulesWindow.close();
		}
		if (varbitTeam == null && redKills.isEmpty() && blueKills.isEmpty()) return;

		varbitTeam = null;
		if (config.autoClear())
		{
			resetKills();
		}
	}

	// --- OBELISK TRACKING ---

	private void scanForObelisk()
	{
		Scene scene = client.getScene();
		Tile[][][] tiles = scene.getTiles();
		int plane = client.getPlane();
		for (Tile[] row : tiles[plane])
		{
			for (Tile tile : row)
			{
				if (tile == null) continue;
				for (GameObject obj : tile.getGameObjects())
				{
					if (obj == null) continue;
					int id = obj.getId();
					if (id == OBELISK_ID_NONE || id == OBELISK_ID_BLUE || id == OBELISK_ID_RED)
					{
						trackedObelisk = obj;
						return;
					}
				}
			}
		}
	}

	@Subscribe
	public void onGameObjectSpawned(GameObjectSpawned event)
	{
		int id = event.getGameObject().getId();
		if (id == OBELISK_ID_NONE || id == OBELISK_ID_BLUE || id == OBELISK_ID_RED)
		{
			trackedObelisk = event.getGameObject();
		}
	}

	@Subscribe
	public void onGameObjectDespawned(GameObjectDespawned event)
	{
		if (event.getGameObject() == trackedObelisk)
		{
			trackedObelisk = null;
		}
	}

	@Subscribe
	public void onMenuEntryAdded(MenuEntryAdded event)
	{
		handleObeliskSacrificeSwap(event);
	}

	private void handleObeliskSacrificeSwap(MenuEntryAdded event)
	{
		if (!config.enableFragging() || !config.preventOffColorDumps() || !obeliskWarnActive) return;
		if (config.dumpOverlayFilter() == ZealgainsConfig.DumpOverlayFilter.SMART_FILTER
				&& !config.alwaysShowDumpOverlay() && !isLocalPlayerInGame()) return;

		String option = event.getOption().toLowerCase();
		if (!option.contains("sacrifice")) return;

		// Match by object ID, or fall back to target name if the ID isn't exposed
		int id = event.getIdentifier();
		boolean isObelisk = (id == OBELISK_ID_NONE || id == OBELISK_ID_BLUE || id == OBELISK_ID_RED)
				|| Text.removeTags(event.getTarget()).toLowerCase().contains("obelisk");

		if (isObelisk)
		{
			event.getMenuEntry().setDeprioritized(true);
		}
	}

	// Promotes Add Friend/Delete to left-click, pushing whatever else is there (Kick, Hop-to, etc.) off left-click.
	// Scoped to the Friends Chat / chat-channel member list only — the standalone Friends List panel uses the
	// same option text but should keep Message as its left-click default, so it must not be touched.
	// Runs on ClientTick (after the menu is fully built for the frame) rather than MenuEntryAdded, since that
	// fires once per entry as the menu is incrementally constructed — too early for the other entries to exist yet.
	//
	// Array position alone is not enough: Add Friend/Delete are natively MenuAction.CC_OP_LOW_PRIORITY, and
	// low-priority entries are right-click only regardless of where they sit in the array. RuneLite's own core
	// Menu Entry Swapper (MenuEntrySwapperPlugin#swap(Menu, MenuEntry[], int, int)) promotes a low-priority
	// entry to CC_OP after moving it into the last slot for exactly this reason — we mirror that here.
	private void reorderFcMemberMenu()
	{
		if (!config.leftClickAddRemove()) return;

		MenuEntry[] entries = client.getMenuEntries();
		int addOrDeleteIndex = -1;
		for (int i = 0; i < entries.length; i++)
		{
			Widget widget = entries[i].getWidget();
			if (widget == null || widget.getId() != InterfaceID.ChatchannelCurrent.LIST) continue;

			String entryOption = entries[i].getOption().toLowerCase();
			if (entryOption.contains("delete") || entryOption.contains("friend"))
			{
				addOrDeleteIndex = i;
				break;
			}
		}
		if (addOrDeleteIndex == -1) return;

		int lastIndex = entries.length - 1;
		MenuEntry addOrDeleteEntry = entries[addOrDeleteIndex];

		if (addOrDeleteIndex != lastIndex)
		{
			MenuEntry displaced = entries[lastIndex];
			entries[addOrDeleteIndex] = displaced;
			entries[lastIndex] = addOrDeleteEntry;
		}

		boolean promoted = addOrDeleteEntry.getType() == MenuAction.CC_OP_LOW_PRIORITY;
		if (promoted)
		{
			addOrDeleteEntry.setType(MenuAction.CC_OP);
		}

		if (addOrDeleteIndex == lastIndex && !promoted) return;

		client.setMenuEntries(entries);
	}

	// --- CHAT MESSAGE HANDLER ---

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		String message = Text.removeTags(event.getMessage()).toLowerCase();

		// Auto-reset on game end — print summary first
		if (event.getType() == ChatMessageType.GAMEMESSAGE || event.getType() == ChatMessageType.SPAM)
		{
			// Avatar back — stop its respawn timer (Creation = blue avatar, Destruction = red avatar)
			if (message.contains("has returned"))
			{
				if (message.contains("avatar of creation")) blueAvatarDeathMillis = -1;
				else if (message.contains("avatar of destruction")) redAvatarDeathMillis = -1;
			}

			if (message.contains("the game has ended") || message.contains("zeal token")
					|| (message.contains("you received") && message.contains("zeal")))
			{
				if (config.autoClear())
				{
					finishGame();
				}
				return;
			}
		}

		if (event.getType() != ChatMessageType.FRIENDSCHAT) return;

		// Only track calls while inside a Soul Wars game (bypassed in dev mode)
		int secondsRemaining = getGameTimeRemaining();
		if (secondsRemaining == -1)
		{
			if (!config.enableCallsOutsideGame()) return;
			secondsRemaining = 0;
		}

		String sender = Text.removeTags(event.getName());

		// Rank broadcast reset — Captain+ only, 15-second cooldown
		if (message.trim().startsWith("!zgreset"))
		{
			FriendsChatManager fcm = client.getFriendsChatManager();
			if (fcm != null)
			{
				FriendsChatRank senderRank = FriendsChatRank.UNRANKED;
				for (FriendsChatMember member : fcm.getMembers())
				{
					if (Text.standardize(member.getName()).equals(Text.standardize(sender)))
					{
						senderRank = member.getRank();
						break;
					}
				}
				if (senderRank.getValue() >= FriendsChatRank.CAPTAIN.getValue())
				{
					long now = System.currentTimeMillis();
					if (now - lastBroadcastReset >= 15_000)
					{
						lastBroadcastReset = now;
						String argsStr = message.trim().substring("!zgreset".length()).trim();
						if (!argsStr.isEmpty())
						{
							String[] broadcastArgs = argsStr.split("\\s+");
							String result = applyTargetedReset(broadcastArgs);
							if (result != null)
							{
								client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
									"<col=" + colorToHex(config.alertCallColor()) + ">Zealgains: " + sender + " reset " + result + "</col>", null);
							}
						}
					}
				}
			}
			return;
		}

		// Runner callouts — decode <gt>/<lt> before tag-stripping so > survives
		String runnerMsg = Text.removeTags(event.getMessage().replace("<gt>", ">").replace("<lt>", "<"))
				.toLowerCase().replaceAll("\\s+", "");
		Matcher runnerMatcher = runnerPattern.matcher(runnerMsg);
		if (runnerMatcher.find())
		{
			String runnerTeam = (runnerMatcher.group(1) != null ? runnerMatcher.group(1) : runnerMatcher.group(2)).toLowerCase();
			if (runnerTeam.equals("r")) redRunners.add(sender);
			else blueRunners.add(sender);
			if (panel != null) panel.updateRunners(redRunners, blueRunners);
			return;
		}

		// Calls must start the message — walk tokens from the beginning, capturing the leading
		// run of same-team call tokens (r1, r123, r1r2r3, "r1 r2 r3", etc.) and stopping at the
		// first token that doesn't start with one. This alone rejects most non-call sentences
		// structurally (e.g. "who has r1?" doesn't start with a call token) without needing a
		// keyword filter. A token only has to *start* with a valid call shape, not match it in
		// full — trailing garbage glued on with no space ("b12\", "b12q") still stops the walk
		// but the call itself still registers, with the garbage folded into the remainder below.
		String[] tokens = message.trim().split("\\s+");
		String callTeam = null;
		StringBuilder callSlots = new StringBuilder();
		int consumedTokens = 0;
		String trailingGarbage = null;
		for (String token : tokens)
		{
			Matcher tokenMatcher = callTokenPattern.matcher(token);
			if (!tokenMatcher.find()) break;
			String t = tokenMatcher.group(1).toLowerCase();
			if (callTeam == null) callTeam = t;
			else if (!callTeam.equals(t)) return; // mixed teams in the leading run — reject
			// group(2) can still contain embedded r/b letters from chains like "r1r2r3" — strip
			// down to digits only before this reaches processCall's char -> slot-number conversion.
			callSlots.append(tokenMatcher.group(2).replaceAll("[^1-5]", ""));
			consumedTokens++;
			if (tokenMatcher.end() < token.length())
			{
				// Garbage glued directly onto the call with no space (e.g. accidentally hitting
				// backslash/quote before Enter) — keep the call, treat the leftover as remainder
				// text subject to the same blocklist as everything else, and stop the call walk.
				trailingGarbage = token.substring(tokenMatcher.end());
				break;
			}
		}
		if (callTeam == null) return; // message doesn't start with a valid call

		// More than one character glued directly onto the call (no space) reads as real text —
		// a username or a word — rather than a fat-fingered keystroke. "b12\" and "b12q" (one
		// stray character) still register; "b12ss" or "b34coolname" (two or more) are rejected
		// outright rather than falling through to the remainder blocklist below.
		if (trailingGarbage != null && trailingGarbage.length() > 1) return;

		// Anything left over after the leading call must not contain a disqualifying word —
		// e.g. "r1 taken by someone else" describes state rather than claiming the slot.
		StringBuilder remainderBuilder = new StringBuilder();
		if (trailingGarbage != null) remainderBuilder.append(trailingGarbage);
		for (int i = consumedTokens; i < tokens.length; i++)
		{
			if (remainderBuilder.length() > 0) remainderBuilder.append(' ');
			remainderBuilder.append(tokens[i]);
		}
		String remainder = remainderBuilder.toString();
		if (remainderContainsBlockedWord(remainder))
		{
			return;
		}

		// Majority world check (uses cached value updated by FC member events)
		if (cachedMajorityWorld != -1 && client.getWorld() != cachedMajorityWorld) return;

		// Cross-world fake call check
		if (config.alertCrossWorld())
		{
			FriendsChatManager fcm = client.getFriendsChatManager();
			if (fcm != null)
			{
				String standardizedSender = Text.standardize(sender).replace('_', ' ');
				for (FriendsChatMember member : fcm.getMembers())
				{
					if (Text.standardize(member.getName()).replace('_', ' ').equals(standardizedSender))
					{
						if (member.getWorld() != client.getWorld())
						{
							sendAlert(sender + " called a fake call from W" + member.getWorld());
							return;
						}
						break;
					}
				}
			}
		}

		String kills = callSlots.toString().replaceAll("[^1-5]", "");
		processCall(callTeam, kills, sender, secondsRemaining);
	}

	// --- COMMANDS ---

	@Subscribe
	public void onCommandExecuted(CommandExecuted event)
	{
		if (event.getCommand().equalsIgnoreCase("zgrules"))
		{
			rulesWindow.open();
		}
		else if (event.getCommand().equalsIgnoreCase("zgreset"))
		{
			String[] args = event.getArguments();
			if (args == null || args.length == 0)
			{
				SwingUtilities.invokeLater(() ->
				{
					int choice = JOptionPane.showConfirmDialog(
							null,
							"Are you sure you want to reset the entire board?",
							"Zealgains — Confirm Reset",
							JOptionPane.YES_NO_OPTION,
							JOptionPane.WARNING_MESSAGE
					);
					if (choice == JOptionPane.YES_OPTION)
					{
						clientThread.invokeLater(() ->
						{
							resetKills();
							client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: All calls reset.", null);
						});
					}
				});
				return;
			}

			String result = applyTargetedReset(args);
			if (result == null)
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: No matching calls found to reset.", null);
			}
			else
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: Reset " + result, null);
			}
		}
		else if (event.getCommand().equalsIgnoreCase("zgteam"))
		{
			int varbit = client.getVarbitValue(VARBIT_SOUL_WARS_TEAM);
			String varbitLabel = varbit == 1 ? "blue (1)" : varbit == 2 ? "red (2)" : "none (0)";

			String localName = client.getLocalPlayer() != null
					? Text.removeTags(client.getLocalPlayer().getName()) : null;
			String callTeam = localName != null ? getSenderTeam(localName) : null;

			String resolved = getLocalTeam();

			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"<col=ffff00>Zealgains Team Debug:</col>", null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Varbit 3815: " + varbitLabel, null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Cached varbitTeam: " + (varbitTeam != null ? varbitTeam : "null"), null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Call-history team: " + (callTeam != null ? callTeam : "null"), null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Resolved team: " + (resolved != null ? resolved : "null (alerts suppressed)"), null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  obeliskWarnActive: " + obeliskWarnActive, null);

			String obeliskColor = trackedObelisk == null ? "null"
					: trackedObelisk.getId() == OBELISK_ID_NONE ? "white/uncaptured"
					: trackedObelisk.getId() == OBELISK_ID_BLUE ? "blue"
					: trackedObelisk.getId() == OBELISK_ID_RED ? "red"
					: "unknown (" + trackedObelisk.getId() + ")";
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  trackedObelisk: " + obeliskColor, null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  hasLocalCall: " + hasLocalCall(), null);

			Widget blueHealthW   = client.getWidget(375, 15);
			Widget blueStrengthW = client.getWidget(375, 19);
			Widget redHealthW    = client.getWidget(375, 16);
			Widget redStrengthW  = client.getWidget(375, 20);
			int blueHealth   = blueHealthW != null ? parseWidgetValue(blueHealthW.getText()) : -1;
			int blueStrength = blueStrengthW != null ? parseWidgetValue(blueStrengthW.getText()) : -1;
			int redHealth    = redHealthW != null ? parseWidgetValue(redHealthW.getText()) : -1;
			int redStrength  = redStrengthW != null ? parseWidgetValue(redStrengthW.getText()) : -1;
			boolean blueAvatarReady = isAvatarReady(blueHealth, maxBlueHealth, blueStrength, maxBlueStrength);
			boolean redAvatarReady = isAvatarReady(redHealth, maxRedHealth, redStrength, maxRedStrength);

			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Blue avatar: HP " + blueHealth + "/" + maxBlueHealth
							+ ", Str " + blueStrength + "/" + maxBlueStrength
							+ ", ready=" + blueAvatarReady, null);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Red avatar: HP " + redHealth + "/" + maxRedHealth
							+ ", Str " + redStrength + "/" + maxRedStrength
							+ ", ready=" + redAvatarReady, null);
			long nowMs = System.currentTimeMillis();
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Respawn timers: Blue " + (blueAvatarDeathMillis < 0 ? "alive" : (nowMs - blueAvatarDeathMillis) / 1000 + "s since death")
							+ ", Red " + (redAvatarDeathMillis < 0 ? "alive" : (nowMs - redAvatarDeathMillis) / 1000 + "s since death")
							+ ", shown=" + getVisibleRespawnSeconds(), null);
			int activity = client.getVarbitValue(VARBIT_SOUL_WARS_ACTIVITY);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Activity: " + activity + "/" + ACTIVITY_MAX + " (" + (activity * 100 / ACTIVITY_MAX) + "%)"
							+ ", warned=" + activityWarned, null);

			Widget redKillsW  = client.getWidget(375, 12);
			Widget blueKillsW = client.getWidget(375, 11);
			String redKillsText  = redKillsW != null ? redKillsW.getText() : null;
			String blueKillsText = blueKillsW != null ? blueKillsW.getText() : null;
			// Clamped with Math.max(0, ...) to match how checkAvatarDump() treats these same widgets.
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"  Red kills banked: " + (redKillsText != null ? Math.max(0, parseWidgetValue(redKillsText)) : "?")
							+ ", Blue kills banked: " + (blueKillsText != null ? Math.max(0, parseWidgetValue(blueKillsText)) : "?")
							+ ", dumpWindowOpen=" + isDumpWindowOpen(), null);
		}
		else if (event.getCommand().equalsIgnoreCase("zgsync"))
		{
			if (!config.enableBanList() || config.banListUrl().trim().isEmpty())
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: Ban list feature is disabled or URL is missing.", null);
				return;
			}
			long now = System.currentTimeMillis();
			long elapsed = now - lastBanListFetch;
			if (elapsed < BAN_LIST_COOLDOWN_MS)
			{
				long secondsLeft = (BAN_LIST_COOLDOWN_MS - elapsed) / 1000;
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: Please wait " + secondsLeft + "s before syncing again.", null);
				return;
			}
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Zealgains: Fetching latest ban list...", null);
			fetchBanList(true);
		}
	}

	// --- CALL PROCESSING ---

	private void processCall(String team, String kills, String sender, int secondsRemaining)
	{
		// Team lock: a player may only call for one team
		String lockedTeam = getSenderTeam(sender);
		if (lockedTeam != null && !lockedTeam.equals(team))
		{
			sendAlert(sender + " is locked to " + lockedTeam.toUpperCase() + " team and cannot call for " + team.toUpperCase() + ".");
			return;
		}

		Map<Integer, String> targetMap = team.equals("r") ? redKills : blueKills;
		boolean overCallAlertTriggered = false;

		// Process requested slots in ascending numeric order (1→5) regardless of how they were
		// typed — e.g. "b21" behaves identically to "b12" — so a reversed multi-digit call doesn't
		// trigger a false "out of order" rejection against a slot claimed earlier in the same call.
		boolean[] requested = new boolean[6];
		for (char c : kills.toCharArray())
		{
			requested[Character.getNumericValue(c)] = true;
		}

		for (int killNumber = 1; killNumber <= 5; killNumber++)
		{
			if (!requested[killNumber]) continue;

			if (killNumber == 5 && !validateKill5(team, sender, secondsRemaining)) continue;

			// Sequential check: kill N requires kill N-1 to be claimed first — reject out-of-order calls
			if (killNumber > 1 && !targetMap.containsKey(killNumber - 1))
			{
				sendAlert(sender + " called " + team.toUpperCase() + killNumber + " out of order — " + team.toUpperCase() + (killNumber - 1) + " must be claimed first.");
				continue;
			}

			// Before 12:00, cap at 3 kills — reject and free the slot for others
			if (secondsRemaining > 720 && getKillsClaimedBy(sender) >= 3)
			{
				if (!overCallAlertTriggered)
				{
					sendAlert(sender + " called more than 3 kills before 12:00 — extra calls ignored.");
					overCallAlertTriggered = true;
				}
				continue;
			}

			String existing = targetMap.putIfAbsent(killNumber, sender);
			if (existing == null)
			{
				if (killNumber == 5) kill5Tick = client.getTickCount();
			}
			else
			{
				// Slot already taken — only alert if it's the local player making the duplicate
				alertLocalPlayerConflict(team, killNumber, sender, existing, targetMap);
			}
		}

		if (panel != null) panel.updateKills(redKills, blueKills);
	}

	private boolean validateKill5(String team, String sender, int secondsRemaining)
	{
		if (team.equals("b"))
		{
			if (secondsRemaining > 720)
			{
				sendAlert("B5 CALLED TOO EARLY BY: " + sender);
				return false;
			}
			if (redKills.containsKey(5))
			{
				if (client.getTickCount() == kill5Tick)
				{
					sendAlert("r5 and b5 called at the same time, " + redKills.get(5) + " (r5) wins the call");
				}
				return false;
			}
		}
		else
		{
			if (blueKills.containsKey(5))
			{
				if (client.getTickCount() == kill5Tick)
				{
					blueKills.remove(5);
					sendAlert("r5 and b5 called at the same time, " + sender + " (r5) wins the call");
				}
				else
				{
					sendAlert("R5 called by " + sender + " is invalid — B5 was already called by " + blueKills.get(5));
					return false;
				}
			}
		}
		return true;
	}

	private void alertLocalPlayerConflict(String team, int killNumber, String sender, String existingClaimer, Map<Integer, String> targetMap)
	{
		if (client.getLocalPlayer() == null) return;
		String localName = client.getLocalPlayer().getName();
		if (localName == null) return;
		if (!Text.standardize(sender).equals(Text.standardize(localName))) return;

		String teamLabel = team.toUpperCase();
		int nextSlot = killNumber + 1;
		while (nextSlot <= 5 && targetMap.containsKey(nextSlot)) nextSlot++;

		String suggestion = nextSlot <= 5 ? teamLabel + nextSlot : "a different kill";
		sendAlert(teamLabel + killNumber + " is already taken by " + existingClaimer + " — " + sender + ", please call " + suggestion);
	}

	// --- LAST FOLLOWED (End-of-Game Summary) ---

	// Last player the user right-clicked -> Follow on during the current game, and the game clock at that moment.
	// Cleared once the summary has printed, when a new game starts, and on logout/hop (not by resetKills(), which also
	// runs on a mid-game !zgreset).
	private String lastFollowed;
	private int lastFollowedSeconds = -1;

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (!config.summaryLastFollowed() || !"Follow".equalsIgnoreCase(Text.removeTags(event.getMenuOption())))
		{
			return;
		}
		int seconds = getGameTimeRemaining();
		if (seconds == -1)
		{
			return; // only follows inside a Soul Wars game count
		}

		String name = null;
		Player player = event.getMenuEntry().getPlayer();
		if (player != null && player.getName() != null)
		{
			name = player.getName();
		}
		else if (event.getMenuTarget() != null)
		{
			// Fallback: the menu target is the coloured name plus "  (level-NN)"
			name = Text.removeTags(event.getMenuTarget()).replaceAll("\\s*\\(level-\\d+\\)\\s*$", "");
		}
		if (name == null)
		{
			return;
		}
		name = Text.removeTags(name).replace('\u00A0', ' ').trim();
		if (!name.isEmpty())
		{
			lastFollowed = name;
			lastFollowedSeconds = seconds;
		}
	}

	private void clearLastFollowed()
	{
		lastFollowed = null;
		lastFollowedSeconds = -1;
	}

	// --- GAME SUMMARY ---

	private void printGameSummary()
	{
		String followedLine = null;
		if (config.summaryLastFollowed() && lastFollowed != null)
		{
			String at = lastFollowedSeconds >= 0
					? " (" + String.format("%d:%02d", lastFollowedSeconds / 60, lastFollowedSeconds % 60) + " remaining)"
					: "";
			followedLine = "<col=" + colorToHex(config.summaryScoreColor()) + ">Last followed — " + lastFollowed + at + "</col>";
		}

		// Nothing to report: no calls and nobody followed
		if (redKills.isEmpty() && blueKills.isEmpty() && followedLine == null) return;

		StringBuilder red = new StringBuilder();
		for (int i = 1; i <= 5; i++)
		{
			if (redKills.containsKey(i))
				red.append("R").append(i).append(": ").append(redKills.get(i)).append("  ");
		}

		StringBuilder blue = new StringBuilder();
		for (int i = 1; i <= 5; i++)
		{
			if (blueKills.containsKey(i))
				blue.append("B").append(i).append(": ").append(blueKills.get(i)).append("  ");
		}

		String timeStr = lastKnownGameSeconds >= 0
				? String.format("%d:%02d", lastKnownGameSeconds / 60, lastKnownGameSeconds % 60)
				: "unknown";

		int[] score = readFinalScore();
		int redScore = score[0];
		int blueScore = score[1];

		String header  = "<col=" + colorToHex(config.summaryHeaderColor()) + ">=== Zealgains: Game Summary ===</col>";
		String redLine = red.length() > 0   ? "<col=" + colorToHex(config.summaryRedColor())  + ">Red Calls — "  + red.toString().trim()  + "</col>" : null;
		String blueLine = blue.length() > 0 ? "<col=" + colorToHex(config.summaryBlueColor()) + ">Blue Calls — " + blue.toString().trim() + "</col>" : null;
		String scoreLine = "<col=" + colorToHex(config.summaryScoreColor()) + ">Final Score — Red " + redScore + " / Blue " + blueScore
				+ "  -  Time remaining: " + timeStr + "</col>";

		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", header, null);
		if (redLine  != null) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", redLine,  null);
		if (blueLine != null) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", blueLine, null);
		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", scoreLine, null);
		if (followedLine != null) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", followedLine, null);
	}

	// Returns {red, blue}. Prefers a live widget read so the score is accurate even if the interface
	// closes on the same tick as game end.
	private int[] readFinalScore()
	{
		Widget redScoreW  = client.getWidget(375, 12);
		Widget blueScoreW = client.getWidget(375, 11);
		int redScore  = (redScoreW  != null && redScoreW.getText()  != null) ? Math.max(0, parseWidgetValue(redScoreW.getText()))  : lastGameRedScore;
		int blueScore = (blueScoreW != null && blueScoreW.getText() != null) ? Math.max(0, parseWidgetValue(blueScoreW.getText())) : lastGameBlueScore;
		return new int[] { redScore, blueScore };
	}

	// Auto-clear at game end: chat summary, last result for the side panel, then reset.
	// lastKnownGameSeconds is only set once a game timer was seen, so leaving the lobby (or the second
	// of the two end-of-game triggers, after the first already reset) doesn't record a result.
	private void finishGame()
	{
		if (config.showGameSummary()) printGameSummary();
		if (panel != null && lastKnownGameSeconds >= 0)
		{
			int[] score = readFinalScore();
			panel.setLastGameResult(score[0], score[1]);
		}
		clearLastFollowed();
		resetKills();
	}

	// --- RESET ---

	// Called from the side panel's Reset button, which runs on the Swing EDT, not the client thread.
	// resetKills() ends up reading live widgets (getGameTimeRemaining() / getLobbyPlayerCount(), both
	// documented "must be captured on the client thread") via panel.updateKills()/updateGameStatus() —
	// calling it directly off-thread was throwing before those reads happened, so the maps got cleared
	// but the panel never repainted, making the reset look like a no-op. Hop onto the client thread first.
	public void resetKillsFromUi()
	{
		clientThread.invokeLater(this::resetKills);
	}

	public void resetKills()
	{
		redKills.clear();
		blueKills.clear();
		redRunners.clear();
		blueRunners.clear();
		disconnectAlerted.clear();

		kill5Tick = -1;
		maxBlueHealth = 0; maxBlueStrength = 0;
		maxRedHealth = 0; maxRedStrength = 0;
		blueAvatarDumpAlerted = false; redAvatarDumpAlerted = false;
		blueEarlyDumpWarned = false; redEarlyDumpWarned = false;
		kill5PreWarnedEarly = false; kill5PreWarnedLate = false;
		blueAvatarSeenAlive = false; redAvatarSeenAlive = false;
		blueAvatarMissingTicks = 0; redAvatarMissingTicks = 0;
		blueAvatarDeathMillis = -1; redAvatarDeathMillis = -1;
		trackedObelisk = null; obeliskWarnActive = false;
		lastGameRedScore = 0; lastGameBlueScore = 0; lastKnownGameSeconds = -1;
		prevTimeAlertSeconds = -1;
		activityWarned = false;
		lobbyPlayerCount = 0; lobbyCountSet = false; prevLobbyTimerSeconds = -1;

		if (panel != null)
		{
			panel.updateKills(redKills, blueKills);
			panel.updateRunners(redRunners, blueRunners);
			panel.updateGameStatus(-1, 0, 0);
		}
	}

	// --- HELPERS ---

	private int getMajorityWorld(FriendsChatManager fcm)
	{
		if (fcm == null || fcm.getCount() == 0) return -1;

		Map<Integer, Integer> worldCounts = new HashMap<>();
		for (FriendsChatMember member : fcm.getMembers())
		{
			int world = member.getWorld();
			if (world > 0) worldCounts.merge(world, 1, Integer::sum);
		}

		return worldCounts.entrySet().stream()
				.max(Map.Entry.comparingByValue())
				.map(Map.Entry::getKey)
				.orElse(-1);
	}

	// Applies a targeted reset for the given args (e.g. ["r34", "b2"]).
	// Returns a formatted result string like "R3 R4 — B1 moved to B3" or null if nothing matched.
	private String applyTargetedReset(String[] args)
	{
		Pattern resetPattern = Pattern.compile("(?i)^([rb])([1-5]+)$");
		StringBuilder summary = new StringBuilder();
		Set<String> affectedTeams = new LinkedHashSet<>();
		for (String arg : args)
		{
			Matcher m = resetPattern.matcher(arg.trim());
			if (!m.matches()) continue;
			String team = m.group(1).toLowerCase();
			Map<Integer, String> targetMap = team.equals("r") ? redKills : blueKills;
			for (char c : m.group(2).toCharArray())
			{
				int killNum = Character.getNumericValue(c);
				if (targetMap.remove(killNum) != null)
				{
					if (killNum == 5) kill5Tick = -1;
					summary.append(team.toUpperCase()).append(killNum).append(" ");
					affectedTeams.add(team);
				}
			}
		}
		String result = summary.toString().trim();
		if (result.isEmpty()) return null;
		StringBuilder reshuffleMsg = new StringBuilder();
		for (String t : affectedTeams) reshuffleTeam(t, reshuffleMsg);
		if (panel != null) panel.updateKills(redKills, blueKills);
		return reshuffleMsg.length() > 0 ? result + " — " + reshuffleMsg : result;
	}

	// Fires an "Alert at Time" for every configured time the countdown crossed since the last tick.
	// Crossing-based (previous tick above target, this tick at/below it) rather than "<= target", so a
	// mid-game plugin load or a new game starting never fires stale alerts for times already passed.
	private void checkTimeAlerts(int seconds)
	{
		int prev = prevTimeAlertSeconds;
		prevTimeAlertSeconds = seconds;
		if (prev == -1 || seconds >= prev) return;

		String raw = config.timeAlerts();
		if (raw == null || raw.trim().isEmpty()) return;

		for (String entry : raw.split(","))
		{
			// Require M:SS — parseLobbyTimer() also accepts bare seconds, so "1250" would silently mean 20:50
			if (!entry.contains(":")) continue;
			int target = parseLobbyTimer(entry.trim());
			if (target < 0 || prev <= target || seconds > target) continue;

			String timeStr = String.format("%d:%02d", target / 60, target % 60);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
					"<col=" + colorToHex(config.timeAlertColor()) + ">Zealgains: Timer alert — " + timeStr + " left</col>", null);
			notifier.notify(config.timeAlertNotification(), "Soul Wars timer: " + timeStr + " left");
		}
	}

	// Fires the Activity Warning once each time the activity bar drops to/below the configured percent.
	// Only while on a team (varbit 3815), and never at 0 — the bar can reset to 0 as the game ends,
	// and at 0 you have already been kicked.
	private void checkActivityWarning(int activity)
	{
		int threshold = config.activityWarningThreshold();
		if (!config.activityWarning() || activity * 100 > threshold * ACTIVITY_MAX)
		{
			activityWarned = false;
			return;
		}
		if (activityWarned || activity <= 0 || client.getVarbitValue(VARBIT_SOUL_WARS_TEAM) == 0) return;
		activityWarned = true;

		int percent = activity * 100 / ACTIVITY_MAX;
		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
				"<col=" + colorToHex(config.activityWarningColor()) + ">Zealgains: Activity at " + percent + "% — do something before you are kicked!</col>", null);
		notifier.notify(config.activityWarningNotification(), "Soul Wars activity at " + percent + "%");

		// Flash-only notification: RuneLite skips notifications entirely while the client is focused
		// unless sendWhenFocused is set, and override=true stops the global notification settings
		// (tray popup, sound, focus) from being applied on top. Sent after the notification above
		// so this flash wins if the user's own notification also flashes.
		FlashNotification flash = config.activityWarningFlash().flash;
		if (flash != FlashNotification.DISABLED)
		{
			notifier.notify(Notification.ON
					.withOverride(true)
					.withInitialized(true)
					.withTray(false)
					.withRequestFocus(RequestFocusType.OFF)
					.withSound(NotificationSound.OFF)
					.withGameMessage(false)
					.withSendWhenFocused(true)
					.withFlash(flash)
					.withFlashColor(config.activityWarningFlashColor()),
					"Soul Wars activity at " + percent + "%");
		}
	}

	private void sendAlert(String message)
	{
		if (config.ruleBreakAlertChat())
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "<col=" + colorToHex(config.alertCallColor()) + ">Zealgains Alert: " + message + "</col>", null);
		notifier.notify(config.enableNotifications(), message);
	}

	private int getKillsClaimedBy(String sender)
	{
		int total = 0;
		for (String player : redKills.values()) if (player.equals(sender)) total++;
		for (String player : blueKills.values()) if (player.equals(sender)) total++;
		return total;
	}

	// Single source of truth for "avatar at full HP+strength" — used by checkAvatarDump() and
	// the ::zgteam debug command so they can never disagree about what "ready" means.
	// A health/strength reading of -1 (widget null/unparseable — e.g. avatar despawned/respawning)
	// always evaluates to not-ready rather than accidentally comparing against an unset max.
	private boolean isAvatarReady(int health, int maxHealth, int strength, int maxStrength)
	{
		return maxHealth > 0 && health >= maxHealth && maxStrength > 0 && strength >= maxStrength;
	}

	// Per-team dump-alert state, read/written by checkTeamDumpAlert() and copied back into the
	// matching blueXxx/redXxx instance fields by checkAvatarDump() right after each call — see the
	// comment on checkTeamDumpAlert() for why these are keyed by avatar (blue/red), not by which
	// team's chat message gets sent.
	private static final class DumpAlertState
	{
		boolean alerted;
		boolean earlyWarned;
	}

	private void checkAvatarDump()
	{
		Widget blueHealthW   = client.getWidget(375, 15);
		Widget blueStrengthW = client.getWidget(375, 19);
		Widget redHealthW    = client.getWidget(375, 16);
		Widget redStrengthW  = client.getWidget(375, 20);

		// Each avatar's widgets read invalid while that avatar is despawned/respawning between
		// kills. Track each value independently instead of bailing the whole tick — otherwise
		// your own avatar respawning would freeze obeliskWarnActive on stale data, even though
		// only the enemy avatar's readiness actually matters for your team's dump decision.
		int blueHealth   = blueHealthW   != null ? parseWidgetValue(blueHealthW.getText())   : -1;
		int blueStrength = blueStrengthW != null ? parseWidgetValue(blueStrengthW.getText()) : -1;
		int redHealth    = redHealthW    != null ? parseWidgetValue(redHealthW.getText())    : -1;
		int redStrength  = redStrengthW  != null ? parseWidgetValue(redStrengthW.getText())  : -1;

		// Track observed maximums so full HP can be detected without hardcoding
		if (blueHealth > maxBlueHealth)     maxBlueHealth   = blueHealth;
		if (blueStrength > maxBlueStrength) maxBlueStrength = blueStrength;
		if (redHealth > maxRedHealth)       maxRedHealth    = redHealth;
		if (redStrength > maxRedStrength)   maxRedStrength  = redStrength;

		// Avatar respawn timer tracking — see the field comment for the detection rules
		long now = System.currentTimeMillis();
		if (blueHealth > 0)
		{
			blueAvatarSeenAlive = true;
			blueAvatarMissingTicks = 0;
			blueAvatarDeathMillis = -1;
		}
		else if (blueAvatarSeenAlive && ++blueAvatarMissingTicks == 2 && blueAvatarDeathMillis < 0)
		{
			blueAvatarDeathMillis = now - 600;
		}
		if (redHealth > 0)
		{
			redAvatarSeenAlive = true;
			redAvatarMissingTicks = 0;
			redAvatarDeathMillis = -1;
		}
		else if (redAvatarSeenAlive && ++redAvatarMissingTicks == 2 && redAvatarDeathMillis < 0)
		{
			redAvatarDeathMillis = now - 600;
		}

		// Derive local team — varbit 3815 is authoritative; falls back to call history
		String localTeam = getLocalTeam();

		// Obelisk warning — computed every tick regardless of whether all four max values are set.
		// White obelisk: never safe regardless of team
		boolean obeliskIsUncaptured = trackedObelisk != null && trackedObelisk.getId() == OBELISK_ID_NONE;
		// Opposite-color obelisk: red player on blue obelisk, or blue player on red obelisk
		boolean obeliskIsWrongColor = trackedObelisk != null && localTeam != null
				&& (("r".equals(localTeam) && trackedObelisk.getId() == OBELISK_ID_BLUE)
				||  ("b".equals(localTeam) && trackedObelisk.getId() == OBELISK_ID_RED));

		if (obeliskIsUncaptured || obeliskIsWrongColor)
		{
			obeliskWarnActive = true;
		}
		else if (trackedObelisk == null || localTeam == null)
		{
			obeliskWarnActive = false;
		}
		else if ("r".equals(localTeam))
		{
			boolean blueAvatarReady = isAvatarReady(blueHealth, maxBlueHealth, blueStrength, maxBlueStrength);
			obeliskWarnActive = isObeliskWarnPending(blueAvatarReady, 12);
		}
		else
		{
			boolean redAvatarReady = isAvatarReady(redHealth, maxRedHealth, redStrength, maxRedStrength);
			obeliskWarnActive = isObeliskWarnPending(redAvatarReady, 11);
		}

		// Players in the game without a specific kill call should never dump, even when the
		// avatar reaches full HP (which would otherwise clear obeliskWarnActive for the
		// assigned caller). Keep the warning on for any uncalled participant.
		if (!obeliskWarnActive && trackedObelisk != null && isLocalPlayerInGame() && !hasLocalCall())
		{
			obeliskWarnActive = true;
		}

		// Note: no "all four maxes established" gate here — isAvatarReady() already returns
		// false for whichever side hasn't been observed yet, and the kill-5 pre-warning below
		// doesn't depend on HP/Strength maxes at all, so it shouldn't be blocked by them either.

		// Alerts are always directed at the player's own team — only show if localTeam is known
		boolean showBlueAlert = "r".equals(localTeam); // blue avatar ready → red team dumps
		boolean showRedAlert  = "b".equals(localTeam); // red avatar ready → blue team dumps
		// Dev override (dumpAlertMode=ALL) bypasses the team lock for testing
		if (config.dumpAlertMode() == ZealgainsConfig.DumpAlertMode.ALL)
		{
			showBlueAlert = true;
			showRedAlert  = true;
		}

		// Fragment gate — suppress alert if local player doesn't have enough to dump
		boolean hasEnoughFragments = config.skipFragmentCheck() || getFragmentCount() >= 16;

		// Kill-5 pre-warning — fires at 5:15 then again at 5:05 when:
		//   - Timer has crossed the threshold (315 / 305)
		//   - Dump window is not yet open
		//   - R5 or B5 has been called (winning team known)
		//   - Actual kill count for that team is 4 (kill 5 is genuinely next)
		// No notification. Not gated by avatarAlerts or team filter.
		// Winning team: "DO NOT DUMP UNTIL X ON TIMER"; everyone else: "DO NOT DUMP"
		int preWarnTime = getGameTimeRemaining();
		if (config.enableFragging() && preWarnTime != -1 && !isDumpWindowOpen())
		{
			boolean fireEarly = !kill5PreWarnedEarly && preWarnTime <= 315;
			boolean fireLate  = !kill5PreWarnedLate  && preWarnTime <= 305;
			if (fireEarly || fireLate)
			{
				boolean redHasWin  = redKills.containsKey(5);
				boolean blueHasWin = blueKills.containsKey(5);
				if (redHasWin || blueHasWin)
				{
					Widget rKW = client.getWidget(375, 12);
					String rKT = rKW != null ? rKW.getText() : null;
					int redKillCount  = rKT != null ? Math.max(0, parseWidgetValue(rKT)) : -1;

					Widget bKW = client.getWidget(375, 11);
					String bKT = bKW != null ? bKW.getText() : null;
					int blueKillCount = bKT != null ? Math.max(0, parseWidgetValue(bKT)) : -1;

					boolean killCountReady = (redHasWin && redKillCount == 4)
							|| (blueHasWin && blueKillCount == 4);
					if (killCountReady)
					{
						String killTimeStr = getEffectivePlayerCount() >= 40 ? "4:45" : "5:00";

						boolean localIsWinner = (redHasWin && "r".equals(localTeam))
								|| (blueHasWin && "b".equals(localTeam));
						String winningTeam = redHasWin ? "Red" : "Blue";
						String chatMsg;
						if (localIsWinner)
						{
							chatMsg = "<col=" + colorToHex(config.avatarAlertColor()) + ">Zealgains: " + winningTeam + " team: Do not dump until " + killTimeStr + " on the timer!</col>";
						}
						else if (localTeam == null)
						{
							// Unknown team — generic safety warning
							chatMsg = "<col=" + colorToHex(config.avatarAlertColor()) + ">Zealgains: DO NOT DUMP</col>";
						}
						else
						{
							chatMsg = null; // losing team — this warning is for the other team
						}

						if (fireEarly)
						{
							if (chatMsg != null && config.showKill5PreWarning()) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", chatMsg, null);
							kill5PreWarnedEarly = true;
						}
						if (fireLate)
						{
							if (chatMsg != null && config.showKill5PreWarning()) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", chatMsg, null);
							kill5PreWarnedLate = true;
						}
					}
				}
			}
		}

		// Blue avatar at full → Red team should dump
		boolean blueReady = isAvatarReady(blueHealth, maxBlueHealth, blueStrength, maxBlueStrength);
		DumpAlertState blueSide = new DumpAlertState();
		blueSide.alerted = blueAvatarDumpAlerted;
		blueSide.earlyWarned = blueEarlyDumpWarned;
		checkTeamDumpAlert("Red", blueReady, blueHealth, blueStrength, showBlueAlert, hasEnoughFragments,
				12, redKills, blueSide);
		blueAvatarDumpAlerted = blueSide.alerted;
		blueEarlyDumpWarned = blueSide.earlyWarned;

		// Red avatar at full → Blue team should dump
		boolean redReady = isAvatarReady(redHealth, maxRedHealth, redStrength, maxRedStrength);
		DumpAlertState redSide = new DumpAlertState();
		redSide.alerted = redAvatarDumpAlerted;
		redSide.earlyWarned = redEarlyDumpWarned;
		checkTeamDumpAlert("Blue", redReady, redHealth, redStrength, showRedAlert, hasEnoughFragments,
				11, blueKills, redSide);
		redAvatarDumpAlerted = redSide.alerted;
		redEarlyDumpWarned = redSide.earlyWarned;
	}

	// Once the enemy avatar reaches full HP+Strength, the obelisk warning normally clears —
	// except when this team's own next dump is kill 5 and the dump window hasn't opened yet
	// (5:00, or 4:45 with 40+ in the FC): the warning must stay on past full HP in that case, or
	// players would dump the winning kill too early. ownKillsWidgetChildId is THIS team's own
	// kill counter (375/12 for red, 375/11 for blue) — checking readiness plus this team's own
	// progress is what decides whether kill 5 is genuinely next. Kill-count unreadable (-1) is
	// treated as "possibly 4" rather than risking a false-clear right when it matters most.
	private boolean isObeliskWarnPending(boolean enemyAvatarReady, int ownKillsWidgetChildId)
	{
		if (!enemyAvatarReady) return true;
		Widget killsW = client.getWidget(375, ownKillsWidgetChildId);
		String killText = killsW != null ? killsW.getText() : null;
		int kills = killText != null ? Math.max(0, parseWidgetValue(killText)) : -1;
		return (kills == 4 || kills == -1) && !isDumpWindowOpen();
	}

	// Shared logic for "this avatar just reached full HP+Strength → the OTHER team should dump" —
	// called once per avatar from checkAvatarDump() with the roles swapped. teamLabel/killsWidgetChildId
	// /ownKillsMap all belong to the team being ALERTED (e.g. "Red"/widget 12/redKills when the
	// BLUE avatar — passed as avatarReady/enemyHealth/enemyStrength — is the one that's ready),
	// since that team's own banked kill count and R5/B5 call are what decide which numbered dump
	// this is for them. state is read/written in place; the caller copies it back into the
	// matching blueXxx/redXxx fields (named after the avatar, not the alerted team — see
	// DumpAlertState) immediately after calling.
	private void checkTeamDumpAlert(String teamLabel, boolean avatarReady, int enemyHealth, int enemyStrength,
			boolean showAlert, boolean hasEnoughFragments, int killsWidgetChildId,
			Map<Integer, String> ownKillsMap, DumpAlertState state)
	{
		if (config.enableFragging() && avatarReady && !state.alerted && showAlert && hasEnoughFragments)
		{
			Widget killsW = client.getWidget(375, killsWidgetChildId);
			int nextKill = (killsW != null ? Math.max(0, parseWidgetValue(killsW.getText())) : 0) + 1;
			// Both teams' live kill counters can legitimately sit at 4 at the same time (they're
			// tallied independently) — the R5/B5 call is what actually designates which team is
			// meant to land the winning kill. Kill 5 messaging must therefore respect that call,
			// not just the live counter, or the non-designated team gets told to dump too.
			boolean isCalledWinner = ownKillsMap.containsKey(5);
			// Kill 5 is gated behind the dump window (5:00 / 4:45) — keep checking until it opens
			if (nextKill == 5 && !isDumpWindowOpen())
			{
				// If 40+ players, warn at 5:05 not to dump at 5:00 — must wait until 4:45
				if (isCalledWinner && !state.earlyWarned)
				{
					int timeRemaining = getGameTimeRemaining();
					if (getEffectivePlayerCount() >= 40 && timeRemaining != -1 && timeRemaining <= 305)
					{
						String warn = teamLabel + " team: 40+ players — do NOT dump at 5:00! Wait until 4:45.";
						if (config.avatarAlertChat()) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "<col=" + colorToHex(config.avatarAlertColor()) + ">Zealgains: " + warn + "</col>", null);
						notifier.notify(config.avatarAlerts(), warn);
						state.earlyWarned = true;
					}
				}
			}
			else
			{
				if (nextKill > 1 && (nextKill != 5 || isCalledWinner))
				{
					String msg;
					if (nextKill == 5)
					{
						String timeStr = getEffectivePlayerCount() >= 40 ? "4:45" : "5:00";
						msg = teamLabel + " team: Dump the winning kill at " + timeStr + "!";
					}
					else
					{
						msg = teamLabel + " team: Avatar is ready for the " + ordinal(nextKill) + " dump";
					}
					if (config.avatarAlertChat()) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "<col=" + colorToHex(config.avatarAlertColor()) + ">Zealgains: " + msg + "</col>", null);
					notifier.notify(config.avatarAlerts(), msg);
					state.alerted = true;
				}
			}
		}
		// Only clear the alerted flags on a confirmed drop below full HP/strength — a transient
		// invalid widget read (-1, e.g. a one-tick UI hiccup) must not re-arm the alert, or it
		// would fire a duplicate "avatar ready to dump" message once the reading recovers even
		// though the avatar never actually left full HP.
		else if (enemyHealth >= 0 && enemyStrength >= 0 && !avatarReady)
		{
			state.alerted = false;
			state.earlyWarned = false;
		}
	}

	private String ordinal(int n)
	{
		switch (n)
		{
			case 1:  return "1st";
			case 2:  return "2nd";
			case 3:  return "3rd";
			default: return n + "th";
		}
	}

	private String colorToHex(Color c)
	{
		return String.format("%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
	}

	// Returns "r", "b", or null. Priority: varbit 3815 (cached) → equipped cape → call history.
	private String getLocalTeam()
	{
		if (varbitTeam == null)
		{
			int v = client.getVarbitValue(VARBIT_SOUL_WARS_TEAM);
			if (v == 1) varbitTeam = "b";
			else if (v == 2) varbitTeam = "r";
		}
		if (varbitTeam != null) return varbitTeam;

		// Fallback: detect team from equipped Soul Wars cape (blue 25208 / red 25207).
		// Useful for players without a call who haven't triggered a varbit update yet.
		ItemContainer equipment = client.getItemContainer(InventoryID.EQUIPMENT);
		if (equipment != null)
		{
			Item cape = equipment.getItem(EquipmentInventorySlot.CAPE.getSlotIdx());
			if (cape != null)
			{
				if (cape.getId() == CAPE_ID_BLUE) return "b";
				if (cape.getId() == CAPE_ID_RED)  return "r";
			}
		}

		String localName = client.getLocalPlayer() != null ? Text.removeTags(client.getLocalPlayer().getName()) : null;
		return localName != null ? getSenderTeam(localName) : null;
	}

	private int getFragmentCount()
	{
		ItemContainer inv = client.getItemContainer(InventoryID.INVENTORY);
		if (inv == null) return 0;
		int count = 0;
		for (Item item : inv.getItems())
		{
			if (item != null && item.getId() == SOUL_FRAGMENT_ITEM_ID)
				count += item.getQuantity();
		}
		return count;
	}

	private boolean isDumpWindowOpen()
	{
		int timeRemaining = getGameTimeRemaining();
		if (timeRemaining == -1) return false;
		return timeRemaining <= (getEffectivePlayerCount() >= 40 ? 285 : 300);
	}

	// Player count for the 40+ dump-timing rules. lobbyPlayerCount (Players: ## field, frozen
	// at game start) is authoritative once captured; only fall back to the live FC member count
	// if the lobby was never captured. The FC roster online is routinely 40+ even in sub-40
	// games, so it must never override a captured lobby count.
	private int getEffectivePlayerCount()
	{
		if (lobbyCountSet) return lobbyPlayerCount;
		FriendsChatManager fcm = client.getFriendsChatManager();
		return fcm != null ? fcm.getCount() : lobbyPlayerCount;
	}

	private int parseWidgetValue(String text)
	{
		if (text == null || text.isEmpty()) return -1;
		String cleaned = Text.removeTags(text).trim();
		StringBuilder digits = new StringBuilder();
		for (char c : cleaned.toCharArray())
		{
			if (Character.isDigit(c)) digits.append(c);
			else if (digits.length() > 0) break;
		}
		if (digits.length() == 0) return -1;
		try { return Integer.parseInt(digits.toString()); }
		catch (NumberFormatException ignored) { return -1; }
	}

	// Parses lobby countdown format "M:SS" → total seconds; returns -1 on invalid input
	private int parseLobbyTimer(String text)
	{
		if (text == null || text.isEmpty() || text.equals("-")) return -1;
		String cleaned = Text.removeTags(text).trim();
		int colon = cleaned.indexOf(':');
		try
		{
			if (colon > 0)
			{
				int mins = Integer.parseInt(cleaned.substring(0, colon).trim());
				int secs = Integer.parseInt(cleaned.substring(colon + 1).trim());
				return mins * 60 + secs;
			}
			return Integer.parseInt(cleaned);
		}
		catch (NumberFormatException ignored) { return -1; }
	}

	private void reshuffleTeam(String team, StringBuilder alertMsg)
	{
		Map<Integer, String> targetMap = team.equals("r") ? redKills : blueKills;
		String T = team.toUpperCase();

		// Collect remaining callers in slot order
		int[] oldSlots = new int[5];
		String[] callers = new String[5];
		int count = 0;
		for (int i = 1; i <= 5; i++)
		{
			String caller = targetMap.get(i);
			if (caller != null) { oldSlots[count] = i; callers[count] = caller; count++; }
		}

		if (count == 0) return;

		// Check for gaps
		boolean hasGaps = false;
		for (int i = 0; i < count; i++)
			if (oldSlots[i] != i + 1) { hasGaps = true; break; }
		if (!hasGaps) return;

		// Rebuild compacted from slot 1
		targetMap.clear();
		StringBuilder moves = new StringBuilder();
		for (int i = 0; i < count; i++)
		{
			int newSlot = i + 1;
			targetMap.put(newSlot, callers[i]);
			if (oldSlots[i] != newSlot)
			{
				if (oldSlots[i] == 5) kill5Tick = -1;
				if (moves.length() > 0) moves.append(", ");
				moves.append(T).append(oldSlots[i]).append(" moved to ").append(T).append(newSlot);
			}
		}

		// Open slots in compact form e.g. "R45"
		// Blue caps at 4 unless timer is at/below 12:00 and R5 hasn't been claimed
		int timeRemaining = getGameTimeRemaining();
		int maxSlot = (team.equals("b") && (timeRemaining == -1 || timeRemaining > 720 || redKills.containsKey(5))) ? 4 : 5;
		StringBuilder open = new StringBuilder(T);
		for (int i = count + 1; i <= maxSlot; i++) open.append(i);

		if (alertMsg.length() > 0) alertMsg.append(" | ");
		alertMsg.append(moves);
		if (open.length() > 1) alertMsg.append(", need ").append(open);
	}

	private String getSenderTeam(String sender)
	{
		String std = Text.standardize(sender);
		for (String player : redKills.values())  if (Text.standardize(player).equals(std)) return "r";
		for (String player : blueKills.values()) if (Text.standardize(player).equals(std)) return "b";
		return null;
	}

	// See CALL_REMAINDER_BLOCKLIST for the word list and why it's checked at all.
	private boolean remainderContainsBlockedWord(String remainder)
	{
		for (String word : CALL_REMAINDER_BLOCKLIST)
		{
			if (remainder.contains(word)) return true;
		}
		return false;
	}

	// Used by the Kick Log to give AKL kicks their own card. False unless Enable Ban List Highlight is on and the list
	// has loaded (the setting is checked too, since the list is only emptied on the next fetch)
	boolean isOnBanList(String name)
	{
		return config.enableBanList() && bannedPlayers.contains(cleanOsrsName(name));
	}

	private String cleanOsrsName(String input)
	{
		if (input == null) return "";
		return Text.standardize(input)
				.replace('_', ' ')
				.replace('-', ' ')
				.replaceAll("[^a-z0-9 ]", "")
				.trim();
	}

	// --- WIDGET / TIMER ---

	public int getGameTimeRemaining()
	{
		Widget timeWidget = client.getWidget(375, 23);
		if (timeWidget == null || timeWidget.isHidden()) return -1;

		String rawText = timeWidget.getText();
		if (rawText == null || rawText.isEmpty()) return -1;

		String text = Text.removeTags(rawText).trim();
		if (!text.matches("\\d+:\\d{2}")) return -1;

		try
		{
			String[] parts = text.split(":");
			return (Integer.parseInt(parts[0]) * 60) + Integer.parseInt(parts[1]);
		}
		catch (NumberFormatException ignored) { return -1; }
	}

	public boolean isInSoulWarsGame()
	{
		return getGameTimeRemaining() != -1;
	}

	// --- CHAT HIGHLIGHT ---

	@Subscribe
	public void onClientTick(ClientTick event)
	{
		if (config.pmCheckerHighlight() || config.highlightOnFl() || config.enableBanList())
		{
			refreshChatHighlights();
		}
		reorderFcMemberMenu();
	}

	private void refreshChatHighlights()
	{
		Widget chatList = client.getWidget(InterfaceID.ChatchannelCurrent.LIST);
		if (chatList == null || chatList.isHidden()) return;

		for (Widget child : chatList.getDynamicChildren())
		{
			String rawText = child.getText();
			if (rawText == null || rawText.isEmpty()) continue;
			if (rawText.startsWith("World ") || rawText.matches("^W\\d+$")) continue;

			String cleanName = Text.removeTags(rawText).trim();
			String std = cleanOsrsName(cleanName);

			java.awt.Color colorToSet = null;

			if (config.enableBanList() && bannedPlayers.contains(std))
				colorToSet = config.banListColor();
			else if (config.pmCheckerHighlight() && client.isFriended(cleanName, true))
				colorToSet = config.pmCheckerColor();
			else if (config.highlightOnFl() && client.isFriended(cleanName, false))
				colorToSet = config.flHighlightColor();

			if (colorToSet != null)
			{
				if (rawText.contains("<col=") || rawText.contains("</col>"))
				{
					child.setText(rawText.replaceAll("(?i)<col=[^>]+>", "").replace("</col>", ""));
				}
				child.setTextColor(colorToSet.getRGB());
			}
		}
	}

	// --- BAN LIST FETCH ---

	/**
	 * @param manual true for ::zgsync, which always reports the result even when the update message is turned off
	 */
	private void fetchBanList(boolean manual)
	{
		if (!config.enableBanList() || config.banListUrl().trim().isEmpty())
		{
			bannedPlayers.clear();
			return;
		}

		lastBanListFetch = System.currentTimeMillis();
		String baseUrl = config.banListUrl().trim();
		String requestUrl = baseUrl + (baseUrl.contains("?") ? "&v=" : "?v=") + System.currentTimeMillis();

		Request request = new Request.Builder()
				.url(requestUrl)
				.cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
				.build();

		httpClient.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.error("Zealgains: Failed to fetch ban list from provided URL", e);
				clientThread.invokeLater(() -> postBanListMessage("Zealgains: Failed to fetch ban list."));
			}

			@Override
			public void onResponse(Call call, Response response) throws IOException
			{
				if (response.isSuccessful() && response.body() != null)
				{
					bannedPlayers.clear();
					String body = response.body().string();
					for (String token : body.split(","))
					{
						String trimmed = token.trim();
						if (trimmed.isEmpty()) continue;
						if (trimmed.startsWith("--")) continue;
						if (trimmed.contains("(Added:")) continue;
						if (trimmed.startsWith("<--")) continue;
						String name = cleanOsrsName(trimmed);
						if (!name.isEmpty()) bannedPlayers.add(name);
					}
					log.info("Zealgains: Successfully loaded {} banned players.", bannedPlayers.size());
					int count = bannedPlayers.size();
					clientThread.invokeLater(() -> {
						if (manual || config.banListUpdateMessage())
						{
							postBanListMessage("Zealgains: Successfully loaded " + count + " banned players.");
						}
						refreshChatHighlights();
					});
				}
				else
				{
					clientThread.invokeLater(() -> postBanListMessage("Zealgains: Failed to load ban list. Response not successful."));
				}
				response.close();
			}
		});
	}

	// Client thread only, for config changes. Fetches now if logged in (a deliberate settings change, so not
	// held to the 5-minute gate), otherwise queues it like any other automatic refresh (see banListFetchPending).
	private void requestBanListRefresh()
	{
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			banListFetchPending = false;
			fetchBanList(false);
		}
		else
		{
			banListFetchPending = true;
		}
	}

	// Client thread only. Dropped if the player logged out while the fetch was in flight — the list is
	// still applied, only the chat line is skipped.
	private void postBanListMessage(String message)
	{
		if (client.getGameState() == GameState.LOGGED_IN && client.getLocalPlayer() != null)
		{
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, null);
		}
	}

	@Provides
	ZealgainsConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(ZealgainsConfig.class);
	}
}
