package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

public class HomeHabitsTest {
    static final LocalDate DAY = LocalDate.of(2026, 11, 21);
    static Habit habit(String name, Habit.Kind kind, int target) { return Habit.create(name, kind, target, kind == Habit.Kind.APP_MINUTES ? "org.example" : kind == Habit.Kind.WEBHOOK ? "pages" : null, DAY); }
    static HomeHabits.Item open(Habit h, int progress) { return new HomeHabits.Item(h, progress, false, true); }
    static HomeHabits.Item done(Habit h, int progress) { return new HomeHabits.Item(h, progress, true, true); }
    static String value(HomeHabits.Item i) { return HomeHabits.value(i, Locale.US); }

    @Test public void measuredHabitsShowTodayAgainstTheGoalWithTheirUnit() {
        assertEquals("6,240 / 8,000", value(open(habit("Steps", Habit.Kind.STEPS, 8000), 6240))); // The name already says steps.
        assertEquals("6,240 / 8,000 steps", value(open(habit("Walk", Habit.Kind.STEPS, 8000), 6240)));
        assertEquals("5 / 10 min", value(open(habit("Meditate", Habit.Kind.MEDITATION_MINUTES, 10), 5)));
        assertEquals("0 / 30 min", value(open(habit("Run", Habit.Kind.WORKOUT_MINUTES, 30), 0)));
        assertEquals("12 / 25 min", value(open(habit("Write", Habit.Kind.FOCUS_MINUTES, 25), 12)));
        assertEquals("4 / 15 min", value(open(habit("Duolingo", Habit.Kind.APP_MINUTES, 15), 4)));
        assertEquals("1 / 3", value(open(habit("GitHub commits", Habit.Kind.GITHUB_COMMITS, 3), 1)));
        assertEquals("1 / 3 commits", value(open(habit("Ship", Habit.Kind.GITHUB_COMMITS, 3), 1)));
        assertEquals("7 / 10", value(open(habit("Pages", Habit.Kind.WEBHOOK, 10), 7))); // A script's number has no unit.
    }

    @Test public void doneHabitsShowTheirNumberAndLeaveTheCheckToTheView() {
        assertEquals("9,120", value(done(habit("Steps", Habit.Kind.STEPS, 8000), 9120)));
        assertEquals("12 min", value(done(habit("Meditate", Habit.Kind.MEDITATION_MINUTES, 10), 12)));
        assertEquals("", value(done(habit("Read", Habit.Kind.MANUAL, 1), 1)));
        assertEquals("not yet", value(open(habit("Read", Habit.Kind.MANUAL, 1), 0)));
    }

    @Test public void notCountedShowsADashNotAZero() {
        assertEquals("—", value(new HomeHabits.Item(habit("Steps", Habit.Kind.STEPS, 8000), 0, false, false)));
        assertEquals("not counted yet", HomeHabits.spoken(new HomeHabits.Item(habit("Steps", Habit.Kind.STEPS, 8000), 0, false, false), Locale.US));
    }

    @Test public void numbersFollowTheLocale() {
        HomeHabits.Item i = open(habit("Walk", Habit.Kind.STEPS, 10000), 6240);
        assertEquals("6.240 / 10.000 steps", HomeHabits.value(i, Locale.GERMANY));
        assertTrue(HomeHabits.value(i, Locale.FRANCE).matches("6\\S240 / 10\\S000 steps")); // A narrow no-break space.
        assertEquals("6,240 / 10,000 steps", HomeHabits.value(i, Locale.UK));
    }

    @Test public void namesShareAColumnAndLongOnesAreClipped() {
        HomeHabits.Shown s = HomeHabits.of(List.of(open(habit("Steps", Habit.Kind.STEPS, 8000), 10), done(habit("Read", Habit.Kind.MANUAL, 1), 1), open(habit("Meditate", Habit.Kind.MEDITATION_MINUTES, 10), 5)), Locale.US);
        assertEquals(List.of("Steps   ", "Read    ", "Meditate"), s.lines().stream().map(HomeHabits.Line::name).toList());
        assertEquals(List.of(false, true, false), s.lines().stream().map(HomeHabits.Line::done).toList());
        assertNull(s.more()); assertNull(s.summary());
        assertEquals("Practise th…", HomeHabits.clip("Practise the piano"));
        assertEquals(HomeHabits.NAME, HomeHabits.clip("Practise the piano").length());
        assertEquals("🎹🎹🎹🎹🎹🎹🎹🎹🎹🎹🎹…", HomeHabits.clip("🎹".repeat(20))); // Never splits an emoji.
        assertEquals("Habits: Steps, 10 of 8,000 steps. Read, done. Meditate, 5 of 10 minutes.", s.spoken());
    }

    @Test public void fourShowWholeAndALongerListFoldsWithOpenOnesFirst() {
        Habit a = habit("A", Habit.Kind.MANUAL, 1), b = habit("B", Habit.Kind.MANUAL, 1), c = habit("C", Habit.Kind.MANUAL, 1), d = habit("D", Habit.Kind.MANUAL, 1), e = habit("E", Habit.Kind.MANUAL, 1), f = habit("F", Habit.Kind.MANUAL, 1);
        HomeHabits.Shown four = HomeHabits.of(List.of(done(a, 1), open(b, 0), open(c, 0), open(d, 0)), Locale.US);
        assertEquals(4, four.lines().size()); assertNull(four.more()); assertEquals("A", four.lines().get(0).name().trim()); // Short lists keep their order.
        HomeHabits.Shown six = HomeHabits.of(List.of(done(a, 1), open(b, 0), done(c, 1), open(d, 0), open(e, 0), done(f, 1)), Locale.US);
        assertEquals(List.of("B", "D", "E"), six.lines().stream().map(l -> l.name().trim()).toList());
        assertEquals("+3 done", six.more()); assertTrue(six.spoken().endsWith("3 more done."));
        HomeHabits.Shown mixed = HomeHabits.of(List.of(open(a, 0), open(b, 0), open(c, 0), open(d, 0), done(e, 1)), Locale.US);
        assertEquals("+2 more", mixed.more());
    }

    @Test public void aLongListAllDoneIsOneLine() {
        List<HomeHabits.Item> all = new java.util.ArrayList<>();
        for (String n : List.of("A", "B", "C", "D", "E")) all.add(done(habit(n, Habit.Kind.MANUAL, 1), 1));
        HomeHabits.Shown s = HomeHabits.of(all, Locale.US);
        assertEquals("All 5 habits done", s.summary()); assertTrue(s.lines().isEmpty()); assertNull(s.more());
        // A short list, all done, still shows each habit's number with its check.
        HomeHabits.Shown few = HomeHabits.of(all.subList(0, 2), Locale.US);
        assertNull(few.summary()); assertEquals(2, few.lines().size());
    }
}
