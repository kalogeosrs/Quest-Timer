package com.questtimer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class QuestTimerOverlayTest
{
    @Test
    public void formatsShortDurations()
    {
        assertEquals("00:00", QuestTimerOverlay.formatDuration(0));
        assertEquals("01:05", QuestTimerOverlay.formatDuration(65_000));
    }

    @Test
    public void formatsLongDurations()
    {
        assertEquals("1:01:05", QuestTimerOverlay.formatDuration(3_665_000));
    }
}
