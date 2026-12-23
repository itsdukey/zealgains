package com.zealgains;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.FriendsChatManager;
import net.runelite.api.FriendsChatMember;
import net.runelite.api.GameState;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatColorType;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.FriendsChatMemberLeft;
import net.runelite.api.events.FriendsChatSync;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.WorldService;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldResult;
import net.runelite.http.api.worlds.WorldType;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Kick Log: logs the local player's confirmed Friends Chat kicks to a side panel and a Discord webhook.
 * Merged in from the standalone Kick History plugin. Registered on the event bus by ZealgainsPlugin
 * while the plugin is running; every handler is a no-op unless "Enable Kick Log" is on.
 */
@Slf4j
class ZealgainsKickLog
{
	private static final String CONFIG_GROUP = "zealgains";

	// Server reply when a kick actually went through (arrives as FRIENDSCHATNOTIFICATION with no sender)
	private static final String KICK_SUCCESS_MESSAGE = "Your request to kick/ban this user was successful.";
	// How long after the kick click the kick may still be confirmed (covers time spent on the confirm dialog)
	private static final long PENDING_TIMEOUT_MS = 30_000;
	// Max gap between the success message and the kicked player's FC leave
	private static final long MATCH_WINDOW_MS = 10_000;

	// Live Discord card: posted the moment the first kick is confirmed, then edited as more kicks land.
	// The card closes (next kick starts a new one) once there's been no Kick click (spam-filter retries included)
	// for the Card Group Time setting (cardClickIdleMs) and no confirmed kick for CARD_CONFIRM_IDLE_MS. The click
	// window is the longer one because click to confirmation took ~7 s in testing.
	private static final int CARD_CLICK_IDLE_MIN_S = 15;
	private static final int CARD_CLICK_IDLE_MAX_S = 45;
	private static final long CARD_CONFIRM_IDLE_MS = 5_000;
	private static final long CARD_MAX_AGE_MS = 120_000; // stop editing a card this old: it has likely scrolled out of view
	private static final int CARD_MAX_KICKS = 25;        // keeps the card well under Discord's 4096-char description limit
	private static final int CARD_MAX_RETRIES = 2;       // per failed post/edit before giving up

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private ZealgainsConfig config;

	@Inject
	private ZealgainsPlugin plugin;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private WorldService worldService;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private Gson gson;

	private ZealgainsKickLogPanel panel;
	private NavigationButton navButton;

	private static class PendingKick
	{
		final String displayName;
		final String standardName;
		final long time;
		final int world;
		long leftAt = -1; // when this player left the FC, -1 if still in it
		// Player had already left before the click landed (e.g. left while the menu was open).
		// The server's success message alone confirms these, any time within PENDING_TIMEOUT_MS of the click.
		boolean goneAtClick;

		PendingKick(String displayName, String standardName, long time, int world)
		{
			this.displayName = displayName;
			this.standardName = standardName;
			this.time = time;
			this.world = world;
		}
	}

	private static class RecentLeave
	{
		final int world;
		final long time;

		RecentLeave(int world, long time)
		{
			this.world = world;
			this.time = time;
		}
	}

	// A confirmed kick on its way to the webhook; kicker and FC captured at confirm time
	private static class ConfirmedKick
	{
		final String displayName;
		final int world;
		final long time;
		final String admin;
		final String fcOwner;

		ConfirmedKick(String displayName, int world, long time, String admin, String fcOwner)
		{
			this.displayName = displayName;
			this.world = world;
			this.time = time;
			this.admin = admin;
			this.fcOwner = fcOwner;
		}
	}

	// All state below is client thread only
	private final List<String> targetFcs = new ArrayList<>();
	private final LinkedList<PendingKick> pendingKicks = new LinkedList<>();
	// Timestamps of kick-success messages not yet matched to a leave
	private final LinkedList<Long> kickSuccesses = new LinkedList<>();
	// Members who left recently (standardized name -> world/time), so a kick clicked just after someone left still knows their world
	private final Map<String, RecentLeave> recentLeaves = new HashMap<>();

	// One Discord message that keeps being edited while kicks continue. Shared between the client thread (adding
	// kicks) and OkHttp/executor threads (send results), so every field is guarded by the card's own lock.
	private static class LiveCard
	{
		final HttpUrl webhookUrl;
		final String admin;
		final String fcOwner;
		final long openedAt;
		final List<ConfirmedKick> kicks = new ArrayList<>();
		String messageId;  // null until Discord returns the posted message
		boolean inFlight;  // a post/edit is on its way; further changes wait and go out together afterwards
		boolean dirty;     // kicks added since the last successful post/edit
		int failures;      // consecutive failed sends

		LiveCard(HttpUrl webhookUrl, String admin, String fcOwner, long openedAt)
		{
			this.webhookUrl = webhookUrl;
			this.admin = admin;
			this.fcOwner = fcOwner;
			this.openedAt = openedAt;
		}
	}

	private LiveCard openCard;          // client thread only; null when no card is accepting kicks
	private long lastKickClickAt;       // client thread only
	private long lastKickConfirmedAt;   // client thread only

	// Set when the user turns the webhook/Kick Log on or enters a new URL; in memory only, so launches/logins never send it
	private volatile boolean connectMessagePending;
	// True while copying Kick History's settings, so those config writes don't count as the user connecting a webhook
	private boolean importing;
	// Kick History check: once per login (not on every region load, which also fires LOGGED_IN), posted a couple of
	// game ticks later because a chat line added the moment LOGGED_IN fires can be wiped as the chatbox loads
	private static final int KICK_HISTORY_CHECK_DELAY_TICKS = 2;
	private boolean kickHistoryCheckOnLogin = true;
	private int kickHistoryCheckTicks; // 0 = nothing pending

	// ── Lifecycle (called by ZealgainsPlugin) ──

	void startUp()
	{
		importKickHistorySettings();

		panel = new ZealgainsKickLogPanel(config, configManager);
		final BufferedImage icon = ImageUtil.loadImageResource(getClass(), "/kick_log.png");
		navButton = NavigationButton.builder()
			.tooltip("Kick Log")
			.icon(icon)
			.priority(11)
			.panel(panel)
			.build();
		updateNavButton();
		updateTargetFcs();
	}

	void shutDown()
	{
		openCard = null; // already posted; any edit in flight still completes
		clearPending();
		clientToolbar.removeNavigation(navButton);
		connectMessagePending = false;
		kickHistoryCheckOnLogin = true;
		kickHistoryCheckTicks = 0;
		targetFcs.clear();
	}

	// One-time copy of the old Kick History plugin's settings, so staff don't have to set everything up again.
	// Only fills Kick Log settings that are still unset; never changes Kick History's own settings.
	private void importKickHistorySettings()
	{
		if (configManager.getConfiguration(CONFIG_GROUP, "kickLogImported") != null)
		{
			return;
		}

		String[][] keys = {
			{"targetFcName", "kickLogTargetFc"},
			{"showSidePanel", "kickLogShowPanel"},
			{"timeFormat", "kickLogTimeFormat"},
			{"dateFormat", "kickLogDateFormat"},
			{"webhookEnabled", "kickLogWebhookEnabled"},
			{"webhookUrl", "kickLogWebhookUrl"},
		};

		importing = true;
		try
		{
			int copied = 0;
			for (String[] key : keys)
			{
				String value = configManager.getConfiguration("kickhistory", key[0]);
				if (value != null && configManager.getConfiguration(CONFIG_GROUP, key[1]) == null)
				{
					configManager.setConfiguration(CONFIG_GROUP, key[1], value);
					copied++;
				}
			}
			configManager.setConfiguration(CONFIG_GROUP, "kickLogImported", "true");
			if (copied > 0)
			{
				log.info("Kick Log: imported {} setting(s) from the Kick History plugin", copied);
			}
		}
		finally
		{
			importing = false;
		}
	}

	// Kick History is installed from the Plugin Hub and not switched off. Running both posts every kick twice.
	// Plugin Hub installs are listed in runelite.externalPlugins; a plugin's on/off state is runelite.<classname>.
	private boolean isKickHistoryRunning()
	{
		String installed = configManager.getConfiguration("runelite", "externalPlugins");
		if (installed == null)
		{
			return false;
		}
		boolean isInstalled = false;
		for (String name : installed.split(","))
		{
			if (name.trim().equals("kick-history"))
			{
				isInstalled = true;
				break;
			}
		}
		return isInstalled && !"false".equals(configManager.getConfiguration("runelite", "kickhistory"));
	}

	private void updateNavButton()
	{
		if (config.kickLogEnabled() && config.kickLogShowPanel())
		{
			clientToolbar.addNavigation(navButton);
		}
		else
		{
			clientToolbar.removeNavigation(navButton);
		}
	}

	private void updateTargetFcs()
	{
		targetFcs.clear();
		String targetFcConfig = config.kickLogTargetFc();
		if (targetFcConfig != null && !targetFcConfig.trim().isEmpty())
		{
			for (String owner : targetFcConfig.split(","))
			{
				if (!owner.trim().isEmpty())
				{
					targetFcs.add(Text.standardize(owner.trim()));
				}
			}
		}
	}

	private void clearPending()
	{
		pendingKicks.clear();
		kickSuccesses.clear();
		recentLeaves.clear();
	}

	// ── Events ──

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!event.getGroup().equals(CONFIG_GROUP) || importing)
		{
			return;
		}

		switch (event.getKey())
		{
			case "kickLogEnabled":
				updateNavButton();
				if (!config.kickLogEnabled())
				{
					// The kick lists belong to the client thread; config changes arrive on the Swing thread
					clientThread.invoke(() ->
					{
						openCard = null;
						clearPending();
					});
				}
				else if (!"true".equals(event.getOldValue()) && config.kickLogWebhookEnabled())
				{
					connectMessagePending = true;
				}
				break;
			case "kickLogShowPanel":
				updateNavButton();
				break;
			case "kickLogTimeFormat":
			case "kickLogDateFormat":
				// Set from the panel's own dropdowns, or by a profile switch: keep the dropdowns in step
				if (panel != null)
				{
					panel.syncFormats();
				}
				break;
			case "kickLogTargetFc":
				clientThread.invoke(this::updateTargetFcs);
				break;
			case "kickLogWebhookEnabled":
				// Only an actual off -> on switch, so profile loads with the same value don't trigger it
				if ("true".equals(event.getNewValue()) && !"true".equals(event.getOldValue()))
				{
					connectMessagePending = true;
				}
				break;
			case "kickLogWebhookUrl":
				String oldUrl = event.getOldValue() == null ? "" : event.getOldValue().trim();
				String newUrl = event.getNewValue() == null ? "" : event.getNewValue().trim();
				if (!newUrl.isEmpty() && !newUrl.equals(oldUrl))
				{
					connectMessagePending = true;
				}
				break;
			default:
				break;
		}
	}

	// GameTick only fires while logged in: closes the live card once kicking stops, and posts the "connected"
	// card once the player's name is known (a change made on the login screen waits until login).
	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (!config.kickLogEnabled())
		{
			return;
		}

		if (kickHistoryCheckTicks > 0 && --kickHistoryCheckTicks == 0)
		{
			warnIfKickHistoryRunning();
		}

		if (openCard != null && !isStillKicking(System.currentTimeMillis()))
		{
			openCard = null;
		}

		if (!connectMessagePending)
		{
			return;
		}

		String playerName = client.getLocalPlayer() != null ? client.getLocalPlayer().getName() : null;
		if (playerName == null)
		{
			return;
		}

		connectMessagePending = false;
		sendConnectedMessage(playerName);
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		if (state == GameState.LOGIN_SCREEN)
		{
			kickHistoryCheckOnLogin = true;
		}

		if (!config.kickLogEnabled())
		{
			return;
		}

		if (state == GameState.HOPPING || state == GameState.LOGIN_SCREEN)
		{
			// A new session of kicking after a hop/logout starts a new card
			openCard = null;
			clearPending();
		}
		else if (state == GameState.LOGGED_IN && kickHistoryCheckOnLogin)
		{
			kickHistoryCheckOnLogin = false;
			kickHistoryCheckTicks = KICK_HISTORY_CHECK_DELAY_TICKS;
		}
	}

	private void warnIfKickHistoryRunning()
	{
		if (!isKickHistoryRunning())
		{
			return;
		}
		// NORMAL/HIGHLIGHT follow the player's chat colours, so it's readable on the transparent and opaque chatbox
		String warning = new ChatMessageBuilder()
			.append(ChatColorType.HIGHLIGHT)
			.append("Zealgains: the Kick History plugin is still on. ")
			.append(ChatColorType.NORMAL)
			.append("Uninstall it (or switch it off), or every kick is posted to Discord twice.")
			.build();
		chatMessageManager.queue(QueuedMessage.builder()
			.type(ChatMessageType.GAMEMESSAGE)
			.runeLiteFormattedMessage(warning)
			.build());
	}

	private boolean isInTargetFC()
	{
		if (targetFcs.isEmpty())
		{
			return false;
		}

		FriendsChatManager fcManager = client.getFriendsChatManager();
		if (fcManager == null || fcManager.getOwner() == null)
		{
			return false;
		}

		return targetFcs.contains(Text.standardize(fcManager.getOwner()));
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (!config.kickLogEnabled())
		{
			return;
		}

		String option = Text.removeTags(event.getMenuOption());
		if (!option.startsWith("Kick") || !isInTargetFC())
		{
			return;
		}

		String target = Text.removeTags(event.getMenuTarget());
		if (target.contains("("))
		{
			target = target.substring(0, target.indexOf("("));
		}

		String displayName = target.trim();
		if (displayName.isEmpty() || displayName.length() > 12)
		{
			return;
		}
		String standardName = Text.standardize(displayName);

		long now = System.currentTimeMillis();
		FriendsChatMember member = findMember(standardName);
		PendingKick kick;

		if (member != null)
		{
			kick = new PendingKick(displayName, standardName, now, member.getWorld());
		}
		else
		{
			// Not in the FC any more: they left before the click landed, so no leave event is coming
			RecentLeave leave = recentLeaves.get(standardName);
			int world = leave != null && now - leave.time <= PENDING_TIMEOUT_MS ? leave.world : -1;
			kick = new PendingKick(displayName, standardName, now, world);
			kick.goneAtClick = true;
			kick.leftAt = now;
		}

		// Clicking the same player again replaces the older entry
		pendingKicks.removeIf(pk -> pk.standardName.equals(standardName));
		pendingKicks.add(kick);

		// Still kicking: keeps the live card open (spam-filter retries count too)
		lastKickClickAt = now;
		log.debug("Kick Log: registered kick target {} on world {}{}", displayName, kick.world,
			kick.goneAtClick ? " (already left the FC)" : "");
	}

	private FriendsChatMember findMember(String standardName)
	{
		FriendsChatManager fcManager = client.getFriendsChatManager();
		if (fcManager != null)
		{
			for (FriendsChatMember member : fcManager.getMembers())
			{
				if (Text.standardize(member.getName()).equals(standardName))
				{
					return member;
				}
			}
		}
		return null;
	}

	@Subscribe
	public void onFriendsChatSync(FriendsChatSync event)
	{
		// Also fires on re-syncs of the current FC; only clear when actually leaving, so re-syncs don't drop kicks in progress
		if (config.kickLogEnabled() && !event.isSync())
		{
			openCard = null; // kicks in another FC go on a new card
			clearPending();
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (!config.kickLogEnabled())
		{
			return;
		}

		// Server notification with no sender; players typing the same text arrive as FRIENDSCHAT with a name
		if (event.getType() != ChatMessageType.FRIENDSCHATNOTIFICATION
			|| (event.getName() != null && !event.getName().isEmpty())
			|| !Text.removeTags(event.getMessage()).equals(KICK_SUCCESS_MESSAGE))
		{
			return;
		}

		if (pendingKicks.isEmpty() || !isInTargetFC())
		{
			return;
		}

		kickSuccesses.add(System.currentTimeMillis());
		matchKicks();
	}

	@Subscribe
	public void onFriendsChatMemberLeft(FriendsChatMemberLeft event)
	{
		if (!config.kickLogEnabled() || !isInTargetFC())
		{
			return;
		}

		String standardLeftName = Text.standardize(event.getMember().getName());
		long now = System.currentTimeMillis();

		recentLeaves.values().removeIf(l -> now - l.time > PENDING_TIMEOUT_MS);
		recentLeaves.put(standardLeftName, new RecentLeave(event.getMember().getWorld(), now));

		for (PendingKick pk : pendingKicks)
		{
			if (pk.leftAt < 0 && pk.standardName.equals(standardLeftName) && now - pk.time <= PENDING_TIMEOUT_MS)
			{
				pk.leftAt = now;
				break;
			}
		}

		matchKicks();
	}

	// Logs a kick only when a success message and the target's FC leave happened within MATCH_WINDOW_MS of each other
	private void matchKicks()
	{
		long now = System.currentTimeMillis();

		// Drop expired entries: targets that never left, leaves with no success, successes with no leave.
		// Targets already gone at click time wait for a success message for the full pending timeout.
		pendingKicks.removeIf(pk -> pk.goneAtClick || pk.leftAt < 0
			? now - pk.time > PENDING_TIMEOUT_MS
			: now - pk.leftAt > MATCH_WINDOW_MS);
		kickSuccesses.removeIf(t -> now - t > MATCH_WINDOW_MS);

		Iterator<PendingKick> it = pendingKicks.iterator();
		while (it.hasNext() && !kickSuccesses.isEmpty())
		{
			PendingKick pk = it.next();
			if (pk.leftAt < 0)
			{
				continue;
			}

			kickSuccesses.removeFirst();
			it.remove();
			log.debug("Kick Log: kick confirmed for {}", pk.displayName);
			handleConfirmedKick(pk);
		}
	}

	private void handleConfirmedKick(PendingKick pk)
	{
		panel.addKick(pk.displayName);

		String adminName = "Unknown";
		if (client.getLocalPlayer() != null && client.getLocalPlayer().getName() != null)
		{
			adminName = client.getLocalPlayer().getName();
		}

		String fcOwner = "Unknown FC";
		FriendsChatManager fcManager = client.getFriendsChatManager();
		if (fcManager != null && fcManager.getOwner() != null)
		{
			fcOwner = Text.removeTags(fcManager.getOwner());
		}

		long now = System.currentTimeMillis();
		lastKickConfirmedAt = now;
		ConfirmedKick kick = new ConfirmedKick(pk.displayName, pk.world, now, adminName, fcOwner);

		// AKL kicks always go out straight away on their own card. Uses the list Zealgains already loaded for
		// ban list highlighting (empty unless Enable Ban List Highlight is on, so then they group normally).
		if (plugin.isOnBanList(pk.displayName))
		{
			sendBanListCard(kick);
		}
		else
		{
			addToLiveCard(kick);
		}
	}

	// ── Discord ──

	// Card Group Time setting in ms, clamped in case the config file holds an out-of-range value
	private long cardClickIdleMs()
	{
		int s = Math.max(CARD_CLICK_IDLE_MIN_S, Math.min(CARD_CLICK_IDLE_MAX_S, config.kickLogCardGroupSeconds()));
		return s * 1_000L;
	}

	// True while the player is still kicking: a Kick click within the Card Group Time or a confirmed kick in
	// the last CARD_CONFIRM_IDLE_MS
	private boolean isStillKicking(long now)
	{
		return now - lastKickClickAt < cardClickIdleMs() || now - lastKickConfirmedAt < CARD_CONFIRM_IDLE_MS;
	}

	// Client thread. Adds a kick to the open card (posting a new card if none is open, or if the open one is for
	// another FC/kicker, full, or too old to keep editing), then sends the update.
	private void addToLiveCard(ConfirmedKick kick)
	{
		HttpUrl url = getWebhookUrl();
		if (url == null)
		{
			openCard = null;
			return;
		}

		LiveCard card = openCard;
		if (card != null)
		{
			synchronized (card)
			{
				if (!card.webhookUrl.equals(url) || !card.fcOwner.equals(kick.fcOwner) || !card.admin.equals(kick.admin)
					|| card.kicks.size() >= CARD_MAX_KICKS || kick.time - card.openedAt >= CARD_MAX_AGE_MS)
				{
					card = null;
				}
			}
		}
		if (card == null)
		{
			card = new LiveCard(url, kick.admin, kick.fcOwner, kick.time);
			openCard = card;
		}

		synchronized (card)
		{
			card.kicks.add(kick);
			card.dirty = true;
		}
		sendCard(card);
	}

	// Any thread. Posts the card (first send) or edits it to show every kick so far. Only one request per card is
	// in flight; kicks added meanwhile go out together in the next edit once it returns.
	private void sendCard(LiveCard card)
	{
		List<ConfirmedKick> kicks;
		String messageId;
		synchronized (card)
		{
			if (card.inFlight || !card.dirty)
			{
				return;
			}
			card.inFlight = true;
			card.dirty = false;
			kicks = new ArrayList<>(card.kicks);
			messageId = card.messageId;
		}

		JsonObject embed = new JsonObject();
		embed.addProperty("title", kicks.size() == 1 ? "Kick Logged" : "Kicks Logged (" + kicks.size() + ")");
		embed.addProperty("color", 0xE74C3C);
		embed.addProperty("description", buildKickDescription(card.admin, card.fcOwner, kicks));

		JsonArray embeds = new JsonArray();
		embeds.add(embed);
		JsonObject payload = new JsonObject();
		payload.add("embeds", embeds);
		RequestBody body = RequestBody.create(MediaType.parse("application/json; charset=utf-8"), gson.toJson(payload));

		Request request;
		if (messageId == null)
		{
			// ?wait=true makes Discord return the created message, so we get its id for later edits
			request = new Request.Builder()
				.url(card.webhookUrl.newBuilder().setQueryParameter("wait", "true").build())
				.post(body)
				.build();
		}
		else
		{
			// Same webhook URL + /messages/<id> (keeps any ?thread_id=, which edits in a thread also need)
			request = new Request.Builder()
				.url(card.webhookUrl.newBuilder().addPathSegment("messages").addPathSegment(messageId).build())
				.patch(body)
				.build();
		}

		okHttpClient.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.warn("Kick Log webhook: {} failed", messageId == null ? "post" : "edit", e);
				retryCard(card, 2_000);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (Response r = response)
				{
					if (r.isSuccessful())
					{
						String newId = null;
						if (messageId == null && r.body() != null)
						{
							JsonObject message = gson.fromJson(r.body().string(), JsonObject.class);
							newId = message != null && message.has("id") ? message.get("id").getAsString() : null;
						}
						synchronized (card)
						{
							if (newId != null)
							{
								card.messageId = newId;
							}
							card.inFlight = false;
							card.failures = 0;
						}
						sendCard(card); // anything added while this was in flight
					}
					else if (r.code() == 404 && messageId != null)
					{
						// Message was deleted in Discord: post a fresh card with every kick so far
						synchronized (card)
						{
							card.messageId = null;
							card.dirty = true;
							card.inFlight = false;
						}
						sendCard(card);
					}
					else if (r.code() == 429)
					{
						// Rate limited: wait as long as Discord asks (seconds, possibly fractional)
						long waitMs = 1_000;
						String retryAfter = r.header("Retry-After");
						if (retryAfter != null)
						{
							try
							{
								waitMs = (long) (Double.parseDouble(retryAfter) * 1000) + 100;
							}
							catch (NumberFormatException ignored)
							{
							}
						}
						retryCard(card, waitMs);
					}
					else
					{
						log.warn("Kick Log webhook returned HTTP {}", r.code());
						retryCard(card, 2_000);
					}
				}
				catch (IOException | RuntimeException e)
				{
					log.warn("Kick Log webhook: couldn't read Discord's reply", e);
					retryCard(card, 2_000);
				}
			}
		});
	}

	// Marks the card for resending and tries again after delayMs, up to CARD_MAX_RETRIES times in a row
	private void retryCard(LiveCard card, long delayMs)
	{
		synchronized (card)
		{
			card.inFlight = false;
			card.dirty = true;
			if (++card.failures > CARD_MAX_RETRIES)
			{
				// Give up for now; the next kick added to this card triggers another attempt
				log.warn("Kick Log webhook: giving up after {} failed attempts", card.failures);
				card.failures = 0;
				return;
			}
		}
		executor.schedule(() -> sendCard(card), delayMs, TimeUnit.MILLISECONDS);
	}

	private void sendBanListCard(ConfirmedKick kick)
	{
		HttpUrl url = getWebhookUrl();
		if (url == null)
		{
			return;
		}

		List<ConfirmedKick> kicks = new ArrayList<>();
		kicks.add(kick);

		JsonObject embed = new JsonObject();
		embed.addProperty("title", "User on AKL");
		embed.addProperty("color", 0x992D22);
		embed.addProperty("description", buildKickDescription(kick.admin, kick.fcOwner, kicks));
		postEmbed(url, embed);
	}

	private void sendConnectedMessage(String playerName)
	{
		HttpUrl url = getWebhookUrl();
		if (url == null)
		{
			return;
		}

		JsonObject embed = new JsonObject();
		embed.addProperty("title", "Kick Log Connected");
		embed.addProperty("color", 0x2ECC71);
		embed.addProperty("description", "**Connected by:** " + escapeMarkdown(playerName));
		embed.addProperty("timestamp", Instant.now().toString());
		postEmbed(url, embed);
	}

	// One line per kick, then the kicker and FC once at the bottom (shared by every kick in the card).
	// Player name in code formatting (exact and easy to copy); other names escaped so "_" can't italicise.
	// <t:unix:t> is Discord's timestamp markup: shows the kick time in each viewer's own time zone.
	private String buildKickDescription(String admin, String fcOwner, List<ConfirmedKick> kicks)
	{
		StringBuilder description = new StringBuilder();
		for (ConfirmedKick kick : kicks)
		{
			description.append('`').append(kick.displayName).append("` · ")
				.append(kick.world > 0 ? "W" + formatWorld(kick.world) : "World unknown")
				.append(" · <t:").append(kick.time / 1000).append(":t>\n");
		}
		description.append("\n**Kicked by:** ").append(escapeMarkdown(admin))
			.append(" · **Friends Chat:** ").append(escapeMarkdown(fcOwner));
		return description.toString();
	}

	// "301 (F2P)" for free-to-play worlds, "302" for members worlds. Uses RuneLite's cached world list;
	// if it hasn't loaded or the world isn't in it, no tag is added.
	private String formatWorld(int world)
	{
		WorldResult worlds = worldService.getWorlds();
		if (worlds != null)
		{
			World w = worlds.findWorld(world);
			if (w != null && !w.getTypes().contains(WorldType.MEMBERS))
			{
				return world + " (F2P)";
			}
		}
		return String.valueOf(world);
	}

	// The webhook URL, or null if the Kick Log or webhook is off, the URL is empty, or it isn't a valid URL
	private HttpUrl getWebhookUrl()
	{
		if (!config.kickLogEnabled() || !config.kickLogWebhookEnabled()
			|| config.kickLogWebhookUrl() == null || config.kickLogWebhookUrl().trim().isEmpty())
		{
			return null;
		}

		// A malformed URL would make Request.Builder throw
		HttpUrl url = HttpUrl.parse(config.kickLogWebhookUrl().trim());
		if (url == null)
		{
			log.warn("Kick Log webhook URL is not a valid URL, skipping webhook");
		}
		return url;
	}

	private void postEmbed(HttpUrl url, JsonObject embed)
	{
		JsonArray embeds = new JsonArray();
		embeds.add(embed);

		JsonObject payload = new JsonObject();
		payload.add("embeds", embeds);

		Request request = new Request.Builder()
			.url(url)
			.post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), gson.toJson(payload)))
			.build();

		okHttpClient.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.warn("Error sending Kick Log webhook", e);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				if (!response.isSuccessful())
				{
					log.warn("Kick Log webhook returned HTTP {}", response.code());
				}
				response.close();
			}
		});
	}

	// Backslash-escapes Discord markdown characters so names display exactly as typed
	private static String escapeMarkdown(String text)
	{
		return text.replaceAll("([\\\\*_~`|>])", "\\\\$1");
	}
}
