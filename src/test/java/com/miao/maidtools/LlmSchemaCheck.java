package com.miao.maidtools;

import com.miao.maidtools.llm.LlmSchema;
import com.miao.maidtools.llm.LlmSchema.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class LlmSchemaCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static Map<String, String> must(LlmSchema schema, String raw, String what) {
        Optional<Map<String, String>> parsed = schema.parse(raw);
        ok(parsed.isPresent(), what + " expected present but was empty");
        return parsed.orElseThrow();
    }

    private static void empty(LlmSchema schema, String raw, String what) {
        checks++;
        if (schema.parse(raw).isPresent()) throw new AssertionError(what + " expected empty for: " + raw);
    }

    public static void main(String[] args) {
        var action = LlmSchema.of("life.ask",
                Field.enumOf("动作", "说话", "安静", "挥手"),
                Field.enumOf("语气", "温柔", "俏皮", "沉静"),
                Field.text("台词", 8));
        var choice = LlmSchema.of("choice",
                Field.number("置信", 0.0, 1.0),
                Field.number("天数", 1, 7),
                Field.ref("记忆"),
                Field.text("词", 8));
        var single = LlmSchema.of("single", Field.text("词", 8));
        var refOnly = LlmSchema.of("ref", Field.ref("记忆"));

        // 8. formatHint
        ok(action.formatHint().equals("动作|语气|台词"), "formatHint");
        ok(refOnly.formatHint().equals("记忆"), "single ref formatHint");

        // 1/2/7. normal parse, trimmed values, order kept
        var normal = must(action, "说话|温柔|今天也要加油呀", "normal");
        ok(normal.get("动作").equals("说话") && normal.get("语气").equals("温柔") && normal.get("台词").equals("今天也要加油呀"), "values");
        ok(List.copyOf(normal.keySet()).equals(List.of("动作", "语气", "台词")), "field order");
        ok(must(action, "  挥手  |  俏皮 |  走吧  ", "trim").get("动作").equals("挥手"), "trim values");
        ok(must(action, "安静｜沉静｜嗯", "full-width pipe").get("台词").equals("嗯"), "full-width separator");

        // 1. fences and surrounding explanation
        ok(must(action, "```\n说话|温柔|好呀\n```", "bare fence").get("台词").equals("好呀"), "bare fence");
        ok(must(action, "```json\n说话|温柔|好呀\n```", "json fence").get("台词").equals("好呀"), "json fence");
        ok(must(action, "好的，结果是：\n说话|温柔|好呀\n希望有帮助", "explanation").get("台词").equals("好呀"), "explanation lines");
        ok(must(single, "```json\nok\n```", "single json fence").get("词").equals("ok"), "single-line fence");
        ok(must(single, "```ok```", "single inline fence").get("词").equals("ok"), "single inline fence");
        ok(must(action, "\uFEFF说话|温柔|好呀", "bom").get("台词").equals("好呀"), "bom stripped");
        ok(must(action, "```\n说话|温柔|好呀", "unclosed fence").get("台词").equals("好呀"), "unclosed fence line ignored");

        // 2. field count is strict
        empty(action, "说话|温柔", "too few");
        empty(action, "说话|温柔|好呀|多余", "too many");
        empty(action, "说话|温柔|", "empty last field");
        empty(action, "说话|温柔|好呀|", "trailing pipe");
        empty(action, "只是普通一句话", "no pipe for multi-field");
        empty(single, "a|b", "single field with pipe is split and rejected");
        empty(single, "词|", "single trailing pipe");
        empty(refOnly, "e1|", "single ref trailing pipe");

        // 3. ENUM
        empty(action, "跳舞|温柔|好呀", "enum not allowed");
        empty(action, "说话|WENROU|好呀", "enum is case sensitive");
        empty(action, "说话|温柔|好呀".replace("说话", ""), "empty enum");
        ok(must(action, "说话|俏皮|好呀", "enum other").get("语气").equals("俏皮"), "enum second value");

        // 4. TEXT
        empty(action, "说话|温柔|", "empty text");
        empty(action, "说话|温柔|123456789", "text too long by code points");
        ok(must(action, "说话|温柔|12345678", "text max length").get("台词").equals("12345678"), "text at max length");
        empty(action, "说话|温柔|第一行\u0007", "control character");
        empty(action, "说话|温柔|有\u00A7颜色", "section sign");
        empty(action, "说话|温柔|https://example.org", "https link");
        empty(action, "说话|温柔|HTTP://EXAMPLE.ORG", "http link case-insensitive");
        var emojiSchema = LlmSchema.of("emoji", Field.text("词", 2));
        ok(must(emojiSchema, "😀😀", "two supplementary code points").get("词").equals("😀😀"), "emoji counted by code point");
        empty(emojiSchema, "😀😀😀", "three supplementary code points too long");
        empty(LlmSchema.of("ctl", Field.text("词", 10)), "tab\u0009here", "tab is control");

        // 7. Map is unmodifiable
        checks++;
        boolean immutable = false;
        try { normal.put("动作", "安静"); } catch (UnsupportedOperationException ex) { immutable = true; }
        ok(immutable, "returned map should be unmodifiable");

        // 5. NUMBER
        ok(must(choice, "0.70|3|e1|好", "numbers valid").get("置信").equals("0.70"), "decimal point zero kept");
        ok(must(choice, "0|1|e99|好", "number bounds inclusive").get("天数").equals("1"), "min bound");
        ok(must(choice, "1|7|-|好", "max bounds inclusive").get("置信").equals("1"), "max bound");
        empty(choice, "70%|3|e1|好", "percent sign invalid");
        empty(choice, "1.01|3|e1|好", "number above max");
        empty(choice, "-0.01|3|e1|好", "number below min");
        empty(choice, "NaN|3|e1|好", "NaN rejected");
        empty(choice, "Infinity|3|e1|好", "Infinity rejected");
        empty(choice, "abc|3|e1|好", "not a number");
        empty(choice, "0.5|0|e1|好", "integer field still enforces min");
        empty(choice, "0.5|8|e1|好", "integer field above max");

        // 6. REF
        ok(must(choice, "0.5|2|e1|好", "ref e1").get("记忆").equals("e1"), "ref e1");
        ok(must(choice, "0.5|2|e99|好", "ref e99").get("记忆").equals("e99"), "ref e99");
        ok(must(choice, "0.5|2|-|好", "ref dash").get("记忆").equals("-"), "ref dash");
        empty(choice, "0.5|2|e0|好", "ref e0");
        empty(choice, "0.5|2|e100|好", "ref e100");
        empty(choice, "0.5|2|E1|好", "ref lowercase only");
        empty(choice, "0.5|2|e01|好", "ref leading zero");
        empty(choice, "0.5|2|ref1|好", "ref format");

        // 1/7. single-field schema takes first non-empty line
        ok(must(single, "  第一行  \n第二行", "single first line").get("词").equals("第一行"), "single first non-empty line");
        ok(must(refOnly, "e7", "ref-only schema").get("记忆").equals("e7"), "ref-only single field");
        ok(must(single, "```\n\n好呀\n```", "single skips blank and fence lines").get("词").equals("好呀"), "single skips blank and fence lines");
        ok(must(single, "说明\n\n好呀", "single first non-empty line").get("词").equals("说明"), "single first non-empty line is content");

        // first pipe line only (boundary 2)
        ok(must(action, "说话|温柔|第一句\n挥手|俏皮|第二句", "two pipe lines").get("台词").equals("第一句"), "only first pipe line parsed");
        empty(action, "舞蹈|温柔|第一句无效\n说话|温柔|第二句有效", "first invalid line is not repaired from second");
        empty(action, "```\n无效\n```", "fence lines are not content");
        empty(action, "", "empty input");
        empty(action, "   \n  ", "blank input");

        // 10. null and strange inputs never throw
        empty(action, null, "null input");
        empty(single, null, "null input single");
        empty(refOnly, null, "null input ref");
        empty(single, "说明\u0007\n好呀", "control char line skipped by line strip? must not succeed with control in text");

        // 9. of() validation
        for (String label : new String[]{"duplicate", "blank", "null field", "no fields", "blank name"}) {
            checks++;
            boolean rejected = false;
            try {
                switch (label) {
                    case "duplicate" -> LlmSchema.of("x", Field.text("a", 3), Field.text("a", 3));
                    case "blank" -> LlmSchema.of("x", Field.text("  ", 3));
                    case "null field" -> LlmSchema.of("x", Field.text("a", 3), null);
                    case "no fields" -> LlmSchema.of("x");
                    default -> Field.text("", 3);
                }
            } catch (IllegalArgumentException ex) { rejected = true; }
            ok(rejected, "of/Field should reject " + label);
        }
        for (String label : new String[]{"enum no values", "text zero length", "number inverted range", "number NaN"}) {
            checks++;
            boolean rejected = false;
            try {
                switch (label) {
                    case "enum no values" -> Field.enumOf("x");
                    case "text zero length" -> Field.text("x", 0);
                    case "number inverted range" -> Field.number("x", 5, 1);
                    default -> Field.number("x", Double.NaN, 1);
                }
            } catch (IllegalArgumentException ex) { rejected = true; }
            ok(rejected, "Field should reject " + label);
        }
        ok(LlmSchema.of("x", Field.enumOf("e", "a", "a", "b")).formatHint().equals("e"), "duplicate enum values collapse safely");

        // performance smoke: repeated parse stays well under budget
        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) action.parse("好的：\n说话|温柔|今天也要加油呀\n```");
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        checks++;
        if (elapsedMs > 400) throw new AssertionError("parse too slow: 2000 calls took " + elapsedMs + " ms");

        System.out.println("LlmSchema: " + checks + " assertions passed; pipes, fences, enums, code points, numbers, refs, strict field count, null and validation; 2000 parses in " + elapsedMs + "ms");
    }
}
