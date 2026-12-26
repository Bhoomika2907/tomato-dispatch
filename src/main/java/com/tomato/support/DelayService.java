package com.tomato.support;

import com.tomato.dto.DelayReport;
import com.tomato.entity.Order;
import com.tomato.entity.OrderStatus;
import com.tomato.repository.OfferRepository;
import com.tomato.repository.OrderRepository;
import com.tomato.service.RiderLocationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
public class DelayService {

    private static final int MAX_ORDERS_CHECKED = 500;

    private final OrderRepository orderRepository;
    private final OfferRepository offerRepository;
    private final RiderLocationService locationService;

    public Optional<Delay> find(Order order) {
        Instant now = Instant.now();
        // A quick look first. Only a late order needs the extra lookups.
        if (DelayRules.find(order, 0, true, now).isEmpty()) {
            return Optional.empty();
        }
        boolean searching = order.getStatus() == OrderStatus.READY && order.getRiderId() == null;
        long ridersAsked = searching ? offerRepository.countByOrderId(order.getId()) : 0;
        boolean riderOnline = order.getRiderId() == null || locationService.find(order.getRiderId()).isPresent();
        return DelayRules.find(order, ridersAsked, riderOnline, now);
    }

    // Paid orders that are late right now, the latest first.
    public DelayReport report() {
        List<DelayReport.Entry> late = new ArrayList<>();
        Map<Delay.Reason, Long> byReason = new TreeMap<>();
        for (Order order : orderRepository.findActivePaid(Limit.of(MAX_ORDERS_CHECKED))) {
            find(order).ifPresent(delay -> {
                late.add(new DelayReport.Entry(order.getId(), order.getStatus(), order.getRestaurantId(),
                        order.getRiderId(), delay.reason(), delay.message(), delay.lateByMinutes()));
                byReason.merge(delay.reason(), 1L, Long::sum);
            });
        }
        late.sort(Comparator.comparingLong(DelayReport.Entry::lateByMinutes).reversed());
        return new DelayReport(late.size(), byReason, late);
    }
}
