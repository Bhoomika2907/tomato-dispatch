package com.tomato.support;

import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

// The backup when Claude is not set up or does not answer.
final class KeywordToolPicker {

    private static final Pattern DELAY = words(
            "late|delay(ed|s)?|slow|stuck|(so|too) long|long time|taking|still (waiting|not)|not arrived|hasn['’]?t (arrived|come)");
    private static final Pattern STATUS = words(
            "where|status|when|arriv(e|es|ed|ing|al)|eta|track(ing)?|how (long|far)|on (its|the) way|delivered|picked (it )?up"
                    + "|rider|driver|delivery (boy|guy|person|partner)|near(by)?|how close|coming|here yet"
                    + "|ready|cook(ed|ing)|prepar(ed|ing)|accepted|cancelled|update|progress|happening");
    // Things we have no tool for. Better to say "I don't know" than to answer a different question.
    private static final Pattern OTHER = words(
            "refund(ed|s)?|cancel|charged|payment|money|price|cost|change|address|coupon|discount|menu|allerg(y|ic|ies)"
                    + "|call|phone|contact|tip|rude|complain(t|ing)?|cold|spilled|wrong (item|food|order)");

    private KeywordToolPicker() {
    }

    static Set<SupportTool> pick(String question) {
        Set<SupportTool> tools = EnumSet.noneOf(SupportTool.class);
        if (OTHER.matcher(question).find()) {
            return tools;
        }
        if (DELAY.matcher(question).find()) {
            tools.add(SupportTool.GET_DELAY_REASON);
        }
        if (STATUS.matcher(question).find()) {
            tools.add(SupportTool.GET_ORDER_STATUS);
        }
        return tools;
    }

    private static Pattern words(String options) {
        return Pattern.compile("\\b(" + options + ")\\b", Pattern.CASE_INSENSITIVE);
    }
}
