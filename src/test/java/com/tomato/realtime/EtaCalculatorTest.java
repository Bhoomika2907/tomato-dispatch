package com.tomato.realtime;

import com.tomato.dto.GeoPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EtaCalculatorTest {

    private static final GeoPoint RESTAURANT = new GeoPoint(12.97, 77.59);
    private static final GeoPoint CUSTOMER = new GeoPoint(12.99, 77.59); // 2.22 km north
    private static final GeoPoint RIDER = new GeoPoint(12.96, 77.59);    // 1.11 km south

    @Test
    void distanceOfOneDegreeOfLatitudeIsAbout111Km() {
        assertEquals(111.2, EtaCalculator.distanceKm(new GeoPoint(12.0, 77.0), new GeoPoint(13.0, 77.0)), 0.1);
    }

    @Test
    void beforePickupItCountsBothTripsAndTheStopAtTheRestaurant() {
        // 3.34 km x 1.3 at 25 km/h = 624 s, plus 120 s at the restaurant
        assertEquals(744, EtaCalculator.secondsToCustomer(RIDER, RESTAURANT, CUSTOMER, false), 3);
    }

    @Test
    void afterPickupOnlyTheTripToTheCustomerCounts() {
        assertEquals(416, EtaCalculator.secondsToCustomer(RESTAURANT, RESTAURANT, CUSTOMER, true), 3);
        assertEquals(0, EtaCalculator.secondsToCustomer(CUSTOMER, RESTAURANT, CUSTOMER, true));
    }
}
