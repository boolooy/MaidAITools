package com.miao.maidtools.promise;

/** Program-generated display text for promises. The model never writes what the player is shown as a promise. */
public final class PromiseText {
    private PromiseText() {}

    /** Promise description without any deadline. label is the site label or the item display name. */
    public static String describe(PromiseCategory c, PromiseCondition cond, String label) {
        if (c == null || cond == null) return "";
        String l = label == null ? "" : label;
        return switch (c) {
            case DO_TOGETHER -> switch (cond.type() == null ? "" : cond.type()) {
                case "weather" -> switch (String.valueOf(cond.value())) {
                    case "rain" -> "下雨时一起看雨";
                    case "snow" -> "下雪时一起看雪";
                    case "clear" -> "晴天时一起晒太阳";
                    default -> "";
                };
                case "time" -> switch (String.valueOf(cond.value())) {
                    case "dawn" -> "一起看日出";
                    case "dusk" -> "一起看日落";
                    case "night" -> "一起看夜空";
                    default -> "";
                };
                default -> "";
            };
            case GO_PLACE -> "一起去" + l;
            case GIVE_ITEM -> "主人带一份" + l + "给我";
            case WAIT_RETURN -> "等主人回来";
        };
    }

    public static String withDays(String described, int days) {
        return (described == null ? "" : described) + "（" + days + "天内）";
    }

    /**
     * Candidate body shown to the model: ordinary offers use 3 days; right-now offers use 1 day and start
     * with "现在" (a supplied now label such as "现在一起看雨" is used as-is).
     */
    public static String candidateDescription(PromiseCategory c, PromiseCondition cond, String label, boolean now) {
        if (!now) return withDays(describe(c, cond, label), 3);
        String base = label == null || label.isBlank() ? describe(c, cond, "") : label.strip();
        if (!base.startsWith("现在")) base = "现在" + base;
        return withDays(base, 1);
    }

    /** Eight-way direction + rounded distance in blocks; never contains coordinates. */
    public static String placeLabel(int dx, int dz, int visits, long daysAgo) {
        double distance = Math.sqrt((double) dx * dx + (double) dz * dz);
        String where;
        if (dx == 0 && dz == 0) {
            where = "附近约0格";
        } else {
            double angle = Math.toDegrees(Math.atan2(dz, dx));
            String dir;
            if (angle >= -22.5 && angle < 22.5) dir = "东";
            else if (angle >= 22.5 && angle < 67.5) dir = "东南";
            else if (angle >= 67.5 && angle < 112.5) dir = "南";
            else if (angle >= 112.5 && angle < 157.5) dir = "西南";
            else if (angle >= 157.5 || angle < -157.5) dir = "西";
            else if (angle >= -157.5 && angle < -112.5) dir = "西北";
            else if (angle >= -112.5 && angle < -67.5) dir = "北";
            else dir = "东北";
            long rounded = Math.round(distance / 10.0) * 10L;
            if (rounded <= 0) rounded = 10;
            where = dir + "方约" + rounded + "格";
        }
        return where + "、去过" + Math.max(0, visits) + "次、上次在" + Math.max(0, daysAgo) + "天前的地方";
    }

    public static String keptLine(PromiseCategory c) {
        if (c == null) return "说好的事，我们做到了。";
        return switch (c) {
            case DO_TOGETHER -> "说好的事，我们真的做到了。";
            case GO_PLACE -> "我们真的到这里了，我记着呢。";
            case GIVE_ITEM -> "谢谢主人，我一直记得这个约定。";
            case WAIT_RETURN -> "主人回来了，我等到了。";
        };
    }

    public static String lapseLine(String described) {
        String d = described == null ? "" : described;
        return "主人，之前说好的「" + d + "」我没能赶上……有点遗憾，不过没关系的。";
    }

    public static String inviteLine(PromiseCondition cond) {
        String value = cond == null ? "" : String.valueOf(cond.value());
        return switch (value) {
            case "rain" -> "说好一起看雨的，就是现在！";
            case "snow" -> "说好一起看雪的，就是现在！";
            case "clear" -> "说好一起晒太阳的，就是现在！";
            case "dawn" -> "说好一起看日出的，就是现在！";
            case "dusk" -> "说好一起看日落的，就是现在！";
            case "night" -> "说好一起看夜空的，就是现在！";
            default -> "说好的事，就是现在！";
        };
    }

    /** One-time chat hint appended to the invite line when the invitation bubble is shown. */
    public static String inviteHint() {
        return "（站到她身边就开始；说“下次吧”可以作罢）";
    }

    /** Chat line shown once on INVITE: "[女仆名] <邀请台词>（站到她身边就开始；说“下次吧”可以作罢）". */
    public static String inviteChatLine(String maidName, PromiseCondition cond) {
        String name = maidName == null || maidName.isBlank() ? "女仆" : maidName.strip();
        return "[" + name + "] " + inviteLine(cond) + inviteHint();
    }

    public static String notYetLine(PromiseCondition cond) {
        String value = cond == null ? "" : String.valueOf(cond.value());
        return switch (value) {
            case "rain" -> "还没下雨呢，等雨来了再一起看吧～";
            case "snow" -> "还没下雪呢，等雪落下来再看吧～";
            case "clear" -> "现在不是晴天呢，等太阳出来再一起晒吧～";
            case "dawn" -> "天还没亮呢，再等等～";
            case "dusk" -> "还没到黄昏呢，再等等～";
            case "night" -> "天还没黑呢，等星星出来再一起看吧～";
            default -> "现在还不行呢，再等等～";
        };
    }

    public static String ritualAbortNote() {
        return "这次没看成，下次再说";
    }

    public static String recallLine(PromiseCondition cond, String described) {
        String d = described == null ? "" : described;
        String moment = "";
        if (cond != null) {
            moment = switch (String.valueOf(cond.value())) {
                case "rain" -> "外面正好在下雨";
                case "snow" -> "外面正好在下雪";
                case "clear" -> "今天正好是晴天";
                case "dawn" -> "天正好快亮了";
                case "dusk" -> "正好是黄昏";
                case "night" -> "正好是夜晚";
                default -> "";
            };
        }
        return "主人，还记得我们说好的「" + d + "」吗？" + (moment.isEmpty() ? "现在正好呢。" : moment + "。");
    }
}
