package dev.still.launcher;

import static org.junit.Assert.assertEquals;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.Test;

/** What holding an app offers about the shortcuts, wherever it's held (report e07d954b: a shortcut found by name). */
public class AppMenuTest {
    private static final ShortcutTimes.Schedule WORK = new ShortcutTimes.Schedule(new BlockWhen.Window(BlockWhen.WEEKDAYS, 9 * 60 + 30, 17 * 60 + 30), false);
    private static final LocalDateTime THURSDAY_0923 = LocalDateTime.of(2026, 12, 24, 9, 23), THURSDAY_1000 = LocalDateTime.of(2026, 12, 24, 10, 0);

    @Test public void aShortcutOffersItsTimesThenRemove() {
        assertEquals(List.of(AppMenu.Offer.WHEN, AppMenu.Offer.REMOVE), AppMenu.offers(true, false));
        assertEquals(List.of(AppMenu.Offer.WHEN, AppMenu.Offer.REMOVE), AppMenu.offers(true, true)); // Full doesn't matter for one already on.
    }

    @Test public void otherAppsOfferAddUntilFull() {
        assertEquals(List.of(AppMenu.Offer.ADD), AppMenu.offers(false, false));
        assertEquals(List.of(), AppMenu.offers(false, true));
    }

    @Test public void theNoteSaysAShortcutsTimesAndWhetherItIsHiddenNow() {
        assertEquals("On your shortcuts.", AppMenu.note(null, THURSDAY_0923));
        assertEquals("On your shortcuts.\nWeekdays 9:30–17:30 · hidden now", AppMenu.note(WORK, THURSDAY_0923));
        assertEquals("On your shortcuts.\nWeekdays 9:30–17:30", AppMenu.note(WORK, THURSDAY_1000));
    }
}
