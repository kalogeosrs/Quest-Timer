package com.questtimer;

import java.awt.Color;
import java.awt.image.BufferedImage;
import net.runelite.api.Quest;
import net.runelite.client.ui.overlay.infobox.InfoBox;

class QuestTimerInfoBox extends InfoBox
{
    private final QuestTimerPlugin plugin;
    private final QuestTimerConfig config;

    QuestTimerInfoBox(BufferedImage image, QuestTimerPlugin plugin, QuestTimerConfig config)
    {
        super(image, plugin);
        this.plugin = plugin;
        this.config = config;
    }

    @Override
    public String getText()
    {
        long millis = plugin.getElapsedMillis();
        // The box is tiny, so long times show as hours and minutes
        return millis >= 3_600_000L
            ? String.format("%dh%02d", millis / 3_600_000L, millis / 60_000L % 60)
            : QuestTimerOverlay.formatDuration(millis);
    }

    @Override
    public Color getTextColor()
    {
        Quest quest = plugin.getActiveQuest();
        return quest != null && plugin.isPaused(quest) ? Color.YELLOW : Color.WHITE;
    }

    @Override
    public String getTooltip()
    {
        Quest quest = plugin.getActiveQuest();
        if (quest == null)
        {
            return null;
        }
        return quest.getName() + (plugin.isPaused(quest) ? " (paused)" : "");
    }

    @Override
    public boolean render()
    {
        return config.display() == QuestTimerConfig.Display.INFOBOX && plugin.getActiveQuest() != null;
    }
}
