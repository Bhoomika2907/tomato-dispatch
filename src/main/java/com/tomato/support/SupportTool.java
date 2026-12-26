package com.tomato.support;

// The only two things support can look up.
public enum SupportTool {
    GET_ORDER_STATUS("get_order_status",
            "Looks up where the customer's order is now and when it should arrive. "
                    + "Use it for questions about progress, location, the rider, arrival time or whether the food is ready."),
    GET_DELAY_REASON("get_delay_reason",
            "Looks up whether the customer's order is late and why. "
                    + "Use it when the customer says the order is late, slow or stuck, or asks why it takes so long.");

    final String toolName;
    final String description;

    SupportTool(String toolName, String description) {
        this.toolName = toolName;
        this.description = description;
    }
}
