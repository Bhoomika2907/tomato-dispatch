package com.tomato.support;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.tomato.support.SupportTool.GET_DELAY_REASON;
import static com.tomato.support.SupportTool.GET_ORDER_STATUS;
import static org.junit.jupiter.api.Assertions.assertEquals;

class KeywordToolPickerTest {

    @Test
    void picksTheRightTool() {
        assertEquals(Set.of(GET_ORDER_STATUS), KeywordToolPicker.pick("Where is my order?"));
        assertEquals(Set.of(GET_ORDER_STATUS), KeywordToolPicker.pick("When will it arrive?"));
        assertEquals(Set.of(GET_DELAY_REASON), KeywordToolPicker.pick("Why is my food so late?"));
        assertEquals(Set.of(GET_ORDER_STATUS, GET_DELAY_REASON), KeywordToolPicker.pick("Where is it? It is late!"));
    }

    @Test
    void picksNothingWhenNoToolCanAnswer() {
        assertEquals(Set.of(), KeywordToolPicker.pick("What is the capital of France?"));
        assertEquals(Set.of(), KeywordToolPicker.pick("When do I get my refund?"));
        assertEquals(Set.of(), KeywordToolPicker.pick("I want to cancel, it is late"));
    }
}
