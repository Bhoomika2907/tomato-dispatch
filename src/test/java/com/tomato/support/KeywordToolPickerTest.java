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
    void understandsEverydayQuestions() {
        for (String question : new String[]{"Is the rider nearby?", "Who is my rider?", "Is my food ready?",
                "Has the driver picked it up?", "Is the restaurant still cooking?", "Any update?",
                "Was my order cancelled?", "What is happening with my order?"}) {
            assertEquals(Set.of(GET_ORDER_STATUS), KeywordToolPicker.pick(question), question);
        }
        assertEquals(Set.of(GET_DELAY_REASON), KeywordToolPicker.pick("It hasn’t come"));
    }

    @Test
    void picksNothingWhenNoToolCanAnswer() {
        assertEquals(Set.of(), KeywordToolPicker.pick("What is the capital of France?"));
        assertEquals(Set.of(), KeywordToolPicker.pick("When do I get my refund?"));
        assertEquals(Set.of(), KeywordToolPicker.pick("I want to cancel, it is late"));
        assertEquals(Set.of(), KeywordToolPicker.pick("My rider was rude"));
        assertEquals(Set.of(), KeywordToolPicker.pick("Can I call the driver?"));
    }
}
