package com.tomato.realtime;

import com.tomato.dto.GeoPoint;

// A simple estimate: straight-line distance, made longer because roads bend, at an average city speed.
public final class EtaCalculator {

    private static final double EARTH_RADIUS_KM = 6371;
    private static final double ROAD_FACTOR = 1.3;
    private static final double SPEED_KM_PER_HOUR = 25;
    private static final long PICKUP_SECONDS = 120;

    private EtaCalculator() {
    }

    public static long secondsToCustomer(GeoPoint rider, GeoPoint restaurant, GeoPoint customer, boolean pickedUp) {
        if (pickedUp) {
            return travelSeconds(rider, customer);
        }
        return travelSeconds(rider, restaurant) + PICKUP_SECONDS + travelSeconds(restaurant, customer);
    }

    private static long travelSeconds(GeoPoint from, GeoPoint to) {
        return Math.round(distanceKm(from, to) * ROAD_FACTOR / SPEED_KM_PER_HOUR * 3600);
    }

    // The haversine formula: distance between two points on a ball.
    static double distanceKm(GeoPoint a, GeoPoint b) {
        double lat = Math.toRadians(b.lat() - a.lat());
        double lng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(lat / 2), 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.pow(Math.sin(lng / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
