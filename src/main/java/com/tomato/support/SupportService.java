package com.tomato.support;

import com.tomato.dto.OrderResponse;
import com.tomato.dto.SupportAnswer;
import com.tomato.dto.SupportRequest;
import com.tomato.dto.TrackingUpdate;
import com.tomato.entity.Order;
import com.tomato.exception.ApiException;
import com.tomato.realtime.TrackingService;
import com.tomato.repository.OrderRepository;
import com.tomato.security.AuthUser;
import com.tomato.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// Claude (or the keyword rules) chooses the tools. This class runs them on real data and
// writes the answer, so every fact comes from the database.
@Slf4j
@Service
@RequiredArgsConstructor
public class SupportService {

    private static final String UNKNOWN =
            "I don't know. I can only tell you where your order is and whether it is late.";

    private final ClaudeToolPicker claude;
    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final TrackingService trackingService;
    private final DelayService delayService;

    public SupportAnswer ask(AuthUser customer, SupportRequest request) {
        UUID orderId = request.orderId() != null ? request.orderId() : newestOrder(customer);
        orderService.get(customer, orderId); // 403 or 404 if it is not this customer's order

        Choice choice = chooseTools(request.question());

        // Read the order after the AI call, so the answer is as fresh as possible.
        OrderResponse order = orderService.get(customer, orderId);
        List<String> sentences = new ArrayList<>();
        if (choice.tools().contains(SupportTool.GET_ORDER_STATUS)) {
            sentences.add(getOrderStatus(order));
        }
        if (choice.tools().contains(SupportTool.GET_DELAY_REASON)) {
            sentences.add(getDelayReason(orderId));
        }
        String answer = sentences.isEmpty() ? UNKNOWN : String.join(" ", sentences);
        List<String> used = choice.tools().stream().map(tool -> tool.toolName).toList();
        return new SupportAnswer(answer, orderId, order.status(), used, choice.chosenBy());
    }

    private record Choice(Set<SupportTool> tools, String chosenBy) {
    }

    private Choice chooseTools(String question) {
        if (claude.isReady()) {
            try {
                return new Choice(claude.pick(question), "claude");
            } catch (RuntimeException ex) {
                log.warn("Claude did not answer, using keyword rules: {}", ex.getMessage());
            }
        }
        return new Choice(KeywordToolPicker.pick(question), "rules");
    }

    private String getOrderStatus(OrderResponse order) {
        TrackingUpdate live = trackingService.currentState(order);
        String arrival = live.etaSeconds() == null ? ""
                : " It should arrive in about " + Math.max(1, Math.round(live.etaSeconds() / 60.0)) + " min.";
        return switch (order.status()) {
            case PLACED -> "Your order is placed and waiting for the restaurant to accept it.";
            case ACCEPTED -> "The restaurant accepted your order and is preparing it.";
            case READY -> order.riderId() == null
                    ? "Your food is ready and we are finding a rider."
                    : "Your food is ready and a rider is coming to pick it up." + arrival;
            case PICKED_UP -> "Your rider has the food and is on the way." + arrival;
            case DELIVERED -> "Your order was delivered.";
            case CANCELLED -> "Your order was cancelled.";
        };
    }

    private String getDelayReason(UUID orderId) {
        Order order = orderRepository.findById(orderId).orElseThrow();
        Optional<Delay> delay = delayService.find(order);
        return delay.map(d -> "It is about " + d.lateByMinutes() + " min late because " + d.message() + ".")
                .orElse("I can't see a delay in our records.");
    }

    private UUID newestOrder(AuthUser customer) {
        return orderRepository.findFirstByCustomerIdOrderByPlacedAtDesc(customer.id())
                .map(Order::getId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "You have no orders yet"));
    }
}
