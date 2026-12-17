package com.miao.maidtools.promise;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Condition of a promise. type is one of weather/time/place/item/return; value is:
 * rain|snow|clear, dawn|dusk|night, a site key (book.sites[i].time), an item id, or "-".
 */
public record PromiseCondition(String type, String value) {
    private static final Pattern PLACE_KEY = Pattern.compile("^\\d{1,19}$");
    private static final Pattern ITEM_ID = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_/.-]+$");

    public static Optional<PromiseCondition> parse(String type, String value) {
        if (type == null || value == null) return Optional.empty();
        boolean valid = switch (type) {
            case "weather" -> value.equals("rain") || value.equals("snow") || value.equals("clear");
            case "time" -> value.equals("dawn") || value.equals("dusk") || value.equals("night");
            case "place" -> isPlaceKey(value);
            case "item" -> ITEM_ID.matcher(value).matches();
            case "return" -> value.equals("-");
            default -> false;
        };
        return valid ? Optional.of(new PromiseCondition(type, value)) : Optional.empty();
    }

    private static boolean isPlaceKey(String value) {
        if (!PLACE_KEY.matcher(value).matches()) return false;
        try {
            return Long.parseLong(value) >= 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    public boolean fits(PromiseCategory category) {
        if (category == null) return false;
        return switch (category) {
            case DO_TOGETHER -> type != null && (type.equals("weather") || type.equals("time"));
            case GO_PLACE -> "place".equals(type);
            case GIVE_ITEM -> "item".equals(type);
            case WAIT_RETURN -> "return".equals(type);
        };
    }
}
