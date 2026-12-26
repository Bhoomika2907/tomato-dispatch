package com.tomato.service;

import com.tomato.dto.PaymentWebhook;
import com.tomato.dto.WebhookResponse;
import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.entity.PaymentStatus;
import com.tomato.exception.ApiException;
import com.tomato.repository.OrderRepository;
import com.tomato.repository.PaymentEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final String PAYMENT_SUCCEEDED = "payment.succeeded";

    private final OrderRepository orderRepository;
    private final PaymentEventRepository paymentEventRepository;

    @Transactional
    public WebhookResponse handle(PaymentWebhook event) {
        if (event == null || event.id() == null || event.id().isBlank()
                || event.id().length() > 200 || event.type() == null) {
            throw badRequest("INVALID_EVENT", "Event id and type are required");
        }
        if (!PAYMENT_SUCCEEDED.equals(event.type())) {
            return new WebhookResponse(true, "ignored");
        }
        if (event.data() == null || event.data().orderId() == null || event.data().amount() == null) {
            throw badRequest("INVALID_EVENT", "data.order_id and data.amount are required");
        }

        Order order = orderRepository.findForUpdate(event.data().orderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        if (event.data().amount().compareTo(order.getTotal()) != 0) {
            throw badRequest("AMOUNT_MISMATCH", "Paid amount does not match the order total");
        }

        boolean isNew = paymentEventRepository.insertIfNew(event.id(), order.getId(), event.data().amount()) == 1;
        if (!isNew) {
            return new WebhookResponse(true, "duplicate");
        }
        if (order.getPaymentStatus() == PaymentStatus.PENDING) {
            order.setPaymentStatus(order.getStatus() == OrderStatus.CANCELLED
                    ? PaymentStatus.REFUND_PENDING
                    : PaymentStatus.PAID);
        }
        return new WebhookResponse(true, "processed");
    }

    private ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}