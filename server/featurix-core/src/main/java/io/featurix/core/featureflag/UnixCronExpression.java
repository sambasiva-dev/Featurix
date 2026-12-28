package io.featurix.core.featureflag;

import org.jspecify.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates a five-field Unix cron expression for a {@code SCHEDULED} value. The schedule is evaluated in UTC, and
 * this class only decides whether the text is a valid expression; it does not compute run times.
 *
 * <p>Each field is a comma-separated list of items. An item is {@code *}, {@code *}{@code /n}, {@code a}, {@code a-b},
 * {@code a/n} (start at {@code a}, run to the field maximum) or {@code a-b/n}. Ranges need {@code a <= b}, and a step
 * must be at least 1. Names are not accepted. Five fields only: minute, hour, day of month, month, day of week.
 */
public final class UnixCronExpression {

    private static final int FIELD_COUNT = 5;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern ITEM = Pattern.compile("(\\*|\\d{1,3}(?:-\\d{1,3})?)(?:/(\\d{1,3}))?");

    /** Inclusive bounds of one cron field. */
    private record Bounds(int min, int max) {
    }

    private static final Bounds[] FIELDS = {
            new Bounds(0, 59),
            new Bounds(0, 23),
            new Bounds(1, 31),
            new Bounds(1, 12),
            new Bounds(0, 7),
    };

    private UnixCronExpression() {
    }

    /**
     * Tells whether text is a valid five-field cron expression. Leading or trailing whitespace is refused; fields may
     * be separated by one or more whitespace characters.
     *
     * @param expression candidate expression, may be {@code null}
     * @return {@code true} when the expression is valid
     */
    public static boolean isValid(@Nullable String expression) {
        if (expression == null || expression.isEmpty() || !expression.equals(expression.strip())) {
            return false;
        }
        String[] fields = WHITESPACE.split(expression);
        if (fields.length != FIELD_COUNT) {
            return false;
        }
        for (int index = 0; index < FIELD_COUNT; index++) {
            if (!validField(fields[index], FIELDS[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean validField(String field, Bounds bounds) {
        for (String item : field.split(",", -1)) {
            if (!validItem(item, bounds)) {
                return false;
            }
        }
        return true;
    }

    private static boolean validItem(String item, Bounds bounds) {
        Matcher matcher = ITEM.matcher(item);
        if (!matcher.matches()) {
            return false;
        }
        String base = matcher.group(1);
        String step = matcher.group(2);
        if (step != null && Integer.parseInt(step) < 1) {
            return false;
        }
        if ("*".equals(base)) {
            return true;
        }
        if (base.contains("-")) {
            String[] range = base.split("-");
            int start = Integer.parseInt(range[0]);
            int end = Integer.parseInt(range[1]);
            return inBounds(start, bounds) && inBounds(end, bounds) && start <= end;
        }
        return inBounds(Integer.parseInt(base), bounds);
    }

    private static boolean inBounds(int value, Bounds bounds) {
        return value >= bounds.min() && value <= bounds.max();
    }
}
