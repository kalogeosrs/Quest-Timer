package com.questtimer;

import java.awt.Color;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(QuestTimerPlugin.CONFIG_GROUP)
public interface QuestTimerConfig extends Config
{
    enum Display
    {
        OVERLAY, INFOBOX, HIDDEN
    }

    @ConfigItem(keyName = "display", name = "On-screen timer",
        description = "Text overlay, small infobox, or hidden (still tracked in the side panel)", position = 1)
    default Display display()
    {
        return Display.INFOBOX;
    }

    @ConfigItem(keyName = "pauseOnLogout", name = "Pause when logged out",
        description = "Only count time while you are logged in", position = 2)
    default boolean pauseOnLogout()
    {
        return true;
    }

    @ConfigItem(keyName = "chatMessage", name = "Finish message",
        description = "Show your time in the chatbox when you finish a quest", position = 3)
    default boolean chatMessage()
    {
        return true;
    }

    @ConfigItem(keyName = "chatColor", name = "Message colour",
        description = "Colour of the finish message", position = 4)
    default Color chatColor()
    {
        return new Color(0, 110, 40);
    }

    @ConfigItem(keyName = "shareTimes", name = "Community stats",
        description = "Send your unpaused quest times and see averages and ranks", position = 5,
        warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers")
    default boolean shareTimes()
    {
        return false;
    }
}
