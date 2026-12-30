package com.questtimer;

import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.api.GameState;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.overlay.infobox.InfoBoxManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;

@Slf4j
@PluginDescriptor(
    name = "Quest Timer",
    description = "Automatically times quest completions.",
    tags = {"quest", "timer", "speedrun", "completion"}
)
public class QuestTimerPlugin extends Plugin
{
    static final String CONFIG_GROUP = "questtimer";
    private static final String TIME_KEY_PREFIX = "time-";
    private static final String PROGRESS_KEY_PREFIX = "progress-";
    private static final int SAVE_EVERY_TICKS = 5;
    // Quest data is not ready the instant you log in, so wait a few ticks
    private static final int LOGIN_WAIT_TICKS = 5;
    private static final int SCAN_EVERY_TICKS = 2;

    // Times from these world types aren't comparable with normal ones
    private static final Set<String> UNRANKED_WORLDS =
        Set.of("SEASONAL", "DEADMAN", "QUEST_SPEEDRUNNING", "TOURNAMENT_WORLD", "BETA_WORLD");

    @Inject private CommunityClient community;
    private volatile Map<String, CommunityClient.Stats> communityStats = Collections.emptyMap();
    @Inject private Client client;
    @Inject private ConfigManager configManager;
    @Inject private ClientToolbar clientToolbar;
    @Inject private OverlayManager overlayManager;
    @Inject private QuestTimerOverlay timerOverlay;
    @Inject private QuestTimerConfig config;
    @Inject private InfoBoxManager infoBoxManager;
    @Inject private ChatMessageManager chatMessageManager;

    private QuestTimerPanel panel;
    private NavigationButton navButton;
    private QuestTimerInfoBox infoBox;

    private final Map<Quest, Long> personalTimes = Collections.synchronizedMap(new EnumMap<>(Quest.class));
    private final Map<Quest, Progress> timers = Collections.synchronizedMap(new EnumMap<>(Quest.class));
    // When time was last added. 0 means not counting yet (logged out)
    private volatile long previousTick;
    private int ticksSinceSave;
    private final Map<Quest, QuestState> lastStates = new EnumMap<>(Quest.class);
    private volatile Quest activeQuest;
    private boolean questDataChanged;
    private int ticksSinceLogin;
    private int ticksSinceScan;

    @Override
    protected void startUp()
    {
        resetTracking();
        loadSavedData();

        panel = injector.getInstance(QuestTimerPanel.class);
        panel.refresh();

        BufferedImage icon = ImageUtil.loadImageResource(getClass(), "panel_icon.png");
        navButton = NavigationButton.builder()
            .tooltip("Quest Timer")
            .icon(icon)
            .priority(7)
            .panel(panel)
            .build();

        clientToolbar.addNavigation(navButton);
        overlayManager.add(timerOverlay);
        infoBox = new QuestTimerInfoBox(icon, this, config);
        infoBoxManager.addInfoBox(infoBox);
    }

    @Override
    protected void shutDown()
    {
        saveTimers();
        infoBoxManager.removeInfoBox(infoBox);
        overlayManager.remove(timerOverlay);
        clientToolbar.removeNavigation(navButton);
        panel = null;
    }

    @Provides
    QuestTimerConfig provideConfig(ConfigManager manager)
    {
        return manager.getConfig(QuestTimerConfig.class);
    }

    // Saved times belong to your character, so they can only be read once it is known
    @Subscribe
    public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
    {
        resetTracking();
        loadSavedData();
        refreshPanel();
    }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        GameState state = event.getGameState();
        if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
        {
            saveTimers();
            resetTracking();
        }
    }

    @Subscribe
    public void onVarbitChanged(VarbitChanged event)
    {
        questDataChanged = true;
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        addTime();
        if (++ticksSinceLogin < LOGIN_WAIT_TICKS)
        {
            return;
        }
        if (++ticksSinceScan < SCAN_EVERY_TICKS || (!questDataChanged && !lastStates.isEmpty()))
        {
            return;
        }
        ticksSinceScan = 0;
        questDataChanged = false;
        scanQuests();
    }

    private void scanQuests()
    {
        boolean firstScan = lastStates.isEmpty();
        boolean changed = false;
        List<Quest> started = new ArrayList<>();

        for (Quest quest : Quest.values())
        {
            QuestState now = quest.getState(client);
            QuestState before = lastStates.put(quest, now);
            changed |= before != now;

            if (before == QuestState.NOT_STARTED && now == QuestState.IN_PROGRESS)
            {
                started.add(quest);
            }
            else if (now == QuestState.FINISHED && timers.containsKey(quest))
            {
                // Only record a finish that we actually watched happen
                if (before == QuestState.IN_PROGRESS)
                {
                    saveTime(quest);
                }
                clearTimer(quest);
            }
        }

        // You can only start one quest at a time, so several at once means data was still loading
        if (started.size() == 1)
        {
            startTimer(started.get(0));
        }
        if (firstScan || changed)
        {
            updateActiveQuest();
            refreshPanel();
        }
        if (firstScan)
        {
            fetchStats(null, 0L);
            promptSharing();
        }
    }

    // Mentioned in chat once, ever
    private void promptSharing()
    {
        if (!config.shareTimes() && configManager.getConfiguration(CONFIG_GROUP, "sharePrompted") == null)
        {
            sendMessage("Quest Timer: open the side panel to turn on community averages and ranks.");
            configManager.setConfiguration(CONFIG_GROUP, "sharePrompted", true);
        }
    }

    private static class Progress
    {
        long elapsed;
        long lastSeen;
        boolean paused;
        boolean everPaused; // paused runs are never shared
        long updated; // when started or resumed, used to pick which timer to show
    }

    private void addTime()
    {
        long now = System.currentTimeMillis();
        synchronized (timers)
        {
            for (Progress timer : timers.values())
            {
                // On the first tick after login, the gap only counts if pause on logout is off
                long since = previousTick != 0 ? previousTick
                    : config.pauseOnLogout() ? now : timer.lastSeen;
                if (!timer.paused)
                {
                    timer.elapsed += Math.max(0L, now - since);
                }
                timer.lastSeen = now;
            }
        }
        previousTick = now;
        if (++ticksSinceSave >= SAVE_EVERY_TICKS)
        {
            saveTimers();
        }
    }

    // Only one quest counts at a time, so time on one never leaks into another
    private void pauseAll()
    {
        synchronized (timers)
        {
            timers.forEach((quest, timer) ->
            {
                // Say so the first time, including when switching quests pauses one
                if (!timer.paused && !timer.everPaused && config.shareTimes())
                {
                    sendMessage("Quest Timer: " + quest.getName() + " was paused, so this run is now unranked.");
                }
                timer.paused = true;
                timer.everPaused = true;
            });
        }
    }

    private void startTimer(Quest quest)
    {
        pauseAll();
        Progress timer = new Progress();
        timer.lastSeen = timer.updated = System.currentTimeMillis();
        timers.put(quest, timer);
        saveTimers();
        log.info("Started quest timer for {}", quest.getName());
    }

    // Called on the client thread by the side panel buttons
    void togglePause(Quest quest)
    {
        Progress timer = timers.get(quest);
        if (timer == null)
        {
            return;
        }
        boolean resume = timer.paused;
        pauseAll();
        timer.paused = !resume;
        timer.updated = System.currentTimeMillis();
        updateActiveQuest();
        saveTimers();
        refreshPanel();
    }

    private void saveTime(Quest quest)
    {
        long elapsed = getElapsedMillis(quest);
        personalTimes.put(quest, elapsed);
        configManager.setRSProfileConfiguration(CONFIG_GROUP, TIME_KEY_PREFIX + quest.name(), Long.toString(elapsed));
        if (config.chatMessage())
        {
            sendMessage("Quest Timer: " + quest.getName() + " finished in "
                + QuestTimerOverlay.formatDuration(elapsed) + ".");
        }
        share(quest, elapsed);
    }

    private void share(Quest quest, long elapsed)
    {
        Progress timer = timers.get(quest);
        boolean unranked = client.getWorldType().stream().anyMatch(type -> UNRANKED_WORLDS.contains(type.name()));
        if (!config.shareTimes() || timer == null || timer.everPaused || unranked)
        {
            return;
        }
        String player = shareId();
        if (player != null)
        {
            community.submit(quest.name(), player, elapsed / 1000L, () -> fetchStats(quest, elapsed));
        }
    }

    // A random ID per character so repeats don't count. It contains nothing about you.
    private String shareId()
    {
        if (configManager.getRSProfileKey() == null)
        {
            return null;
        }
        String id = configManager.getRSProfileConfiguration(CONFIG_GROUP, "shareId");
        if (id == null)
        {
            id = UUID.randomUUID().toString();
            configManager.setRSProfileConfiguration(CONFIG_GROUP, "shareId", id);
        }
        return id;
    }

    private void fetchStats(Quest finished, long elapsed)
    {
        if (!config.shareTimes())
        {
            communityStats = Collections.emptyMap();
            refreshPanel();
            return;
        }
        community.fetch(shareId(), stats ->
        {
            communityStats = stats;
            refreshPanel();
            if (finished != null && config.chatMessage())
            {
                sendComparison(elapsed, stats.get(finished.name()));
            }
        });
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (CONFIG_GROUP.equals(event.getGroup()) && "shareTimes".equals(event.getKey()))
        {
            fetchStats(null, 0L);
        }
    }

    CommunityClient.Stats getStats(Quest quest)
    {
        return communityStats.get(quest.name());
    }

    private void sendComparison(long elapsed, CommunityClient.Stats stats)
    {
        if (stats == null)
        {
            return;
        }
        long average = stats.average * 1000L;
        String text = "Quest Timer: average " + QuestTimerOverlay.formatDuration(average) + ", you were "
            + QuestTimerOverlay.formatDuration(Math.abs(average - elapsed))
            + (elapsed <= average ? " faster!" : " slower.");
        if (stats.top != null)
        {
            text += " #" + stats.position + " of " + stats.count
                + (stats.rank == null ? "" : " (" + stats.rank + ")");
        }
        sendMessage(text);
    }

    // Shown only in your own chatbox
    private void sendMessage(String text)
    {
        chatMessageManager.queue(QueuedMessage.builder()
            .type(ChatMessageType.CONSOLE)
            .runeLiteFormattedMessage(new ChatMessageBuilder().append(config.chatColor(), text).build())
            .build());
    }

    private void clearTimer(Quest quest)
    {
        timers.remove(quest);
        configManager.unsetRSProfileConfiguration(CONFIG_GROUP, PROGRESS_KEY_PREFIX + quest.name());
    }

    private void saveTimers()
    {
        ticksSinceSave = 0;
        synchronized (timers)
        {
            timers.forEach((quest, t) -> configManager.setRSProfileConfiguration(CONFIG_GROUP,
                PROGRESS_KEY_PREFIX + quest.name(),
                t.elapsed + "," + t.lastSeen + "," + t.paused + "," + t.updated + "," + t.everPaused));
        }
    }

    // The screen shows the timer you most recently started or resumed
    private void updateActiveQuest()
    {
        Quest newest = null;
        synchronized (timers)
        {
            for (Map.Entry<Quest, Progress> entry : timers.entrySet())
            {
                if (newest == null || entry.getValue().updated > timers.get(newest).updated)
                {
                    newest = entry.getKey();
                }
            }
        }
        activeQuest = newest;
    }

    private void resetTracking()
    {
        lastStates.clear();
        previousTick = 0L;
        ticksSinceLogin = 0;
        ticksSinceScan = 0;
        questDataChanged = false;
    }

    private void loadSavedData()
    {
        personalTimes.clear();
        timers.clear();
        for (Quest quest : Quest.values())
        {
            load(personalTimes, TIME_KEY_PREFIX, quest);
            loadTimer(quest);
        }
        updateActiveQuest();
    }

    private void loadTimer(Quest quest)
    {
        String value = configManager.getRSProfileConfiguration(CONFIG_GROUP, PROGRESS_KEY_PREFIX + quest.name());
        if (value == null)
        {
            return;
        }
        try
        {
            String[] parts = value.split(",");
            Progress timer = new Progress();
            timer.elapsed = Long.parseLong(parts[0]);
            timer.lastSeen = Long.parseLong(parts[1]);
            timer.paused = Boolean.parseBoolean(parts[2]);
            timer.updated = Long.parseLong(parts[3]);
            // Older saves didn't track this, so don't share them
            timer.everPaused = parts.length < 5 || Boolean.parseBoolean(parts[4]);
            timers.put(quest, timer);
        }
        catch (RuntimeException ex)
        {
            log.warn("Ignoring invalid saved timer for {}", quest.getName());
        }
    }

    private void load(Map<Quest, Long> target, String prefix, Quest quest)
    {
        String value = configManager.getRSProfileConfiguration(CONFIG_GROUP, prefix + quest.name());
        if (value == null)
        {
            return;
        }
        try
        {
            target.put(quest, Long.parseLong(value));
        }
        catch (NumberFormatException ex)
        {
            log.warn("Ignoring invalid saved Quest Timer value for {}", quest.getName());
        }
    }

    private void refreshPanel()
    {
        if (panel != null)
        {
            SwingUtilities.invokeLater(panel::refresh);
        }
    }

    long getElapsedMillis()
    {
        Quest quest = activeQuest;
        return quest == null ? 0L : getElapsedMillis(quest);
    }

    long getElapsedMillis(Quest quest)
    {
        Progress timer = timers.get(quest);
        if (timer == null)
        {
            return 0L;
        }
        long last = previousTick;
        boolean counting = !timer.paused && last != 0;
        return timer.elapsed + (counting ? Math.max(0L, System.currentTimeMillis() - last) : 0L);
    }

    boolean isUnranked(Quest quest)
    {
        Progress timer = timers.get(quest);
        return timer != null && timer.everPaused;
    }

    boolean isPaused(Quest quest)
    {
        Progress timer = timers.get(quest);
        return timer != null && timer.paused;
    }

    List<Quest> getTimedQuests()
    {
        synchronized (timers)
        {
            return new ArrayList<>(timers.keySet());
        }
    }

    Quest getActiveQuest()
    {
        return activeQuest;
    }

    Long getPersonalTime(Quest quest)
    {
        return personalTimes.get(quest);
    }
}
