package com.questtimer;

import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.Quest;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.PanelComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;
import net.runelite.client.ui.overlay.components.LineComponent;

public class QuestTimerOverlay extends Overlay
{
    private final QuestTimerPlugin plugin;
    private final PanelComponent panelComponent = new PanelComponent();

    private final QuestTimerConfig config;

    @Inject
    private QuestTimerOverlay(QuestTimerPlugin plugin, QuestTimerConfig config)
    {
        this.config = config;
        this.plugin = plugin;
        setPosition(OverlayPosition.TOP_LEFT);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(PRIORITY_HIGH);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        Quest quest = plugin.getActiveQuest();
        if (quest == null || config.display() != QuestTimerConfig.Display.OVERLAY)
        {
            return null;
        }

        panelComponent.getChildren().clear();
        panelComponent.getChildren().add(TitleComponent.builder()
            .text(plugin.isPaused(quest) ? "Quest Timer (paused)" : "Quest Timer")
            .build());
        panelComponent.getChildren().add(LineComponent.builder()
            .left(quest.getName())
            .right(formatDuration(plugin.getElapsedMillis()))
            .build());
        return panelComponent.render(graphics);
    }

    static String formatDuration(long millis)
    {
        long totalSeconds = millis / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return hours > 0
            ? String.format("%d:%02d:%02d", hours, minutes, seconds)
            : String.format("%02d:%02d", minutes, seconds);
    }
}
