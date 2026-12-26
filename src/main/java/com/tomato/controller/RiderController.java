package com.tomato.controller;

import com.tomato.dispatch.OfferService;
import com.tomato.dto.GeoPoint;
import com.tomato.dto.NearbyRider;
import com.tomato.dto.OfferResponse;
import com.tomato.dto.OffersResponse;
import com.tomato.dto.RiderLocation;
import com.tomato.exception.ApiException;
import com.tomato.service.RiderLocationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@RequiredArgsConstructor
public class RiderController {

    private static final int MAX_NEARBY = 50;

    private final RiderLocationService locationService;
    private final OfferService offerService;

    @PostMapping("/{id}/location")
    @PreAuthorize("hasRole('RIDER') and principal.id().toString() == #p0.toString()")
    public RiderLocation recordLocation(@PathVariable("id") UUID id, @Valid @RequestBody GeoPoint point) {
        return locationService.record(id, point);
    }

    @GetMapping("/{id}/location")
    @PreAuthorize("hasRole('ADMIN') or principal.id().toString() == #p0.toString()")
    public RiderLocation getLocation(@PathVariable("id") UUID id) {
        return locationService.find(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_OFFLINE", "Rider is offline"));
    }

    @GetMapping("/{id}/offers")
    @PreAuthorize("hasRole('RIDER') and principal.id().toString() == #p0.toString()")
    public OffersResponse offers(@PathVariable("id") UUID id) {
        return new OffersResponse(offerService.findOpen(id));
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @PreAuthorize("hasRole('RIDER') and principal.id().toString() == #p0.toString()")
    public OfferResponse accept(@PathVariable("id") UUID id, @PathVariable("offerId") UUID offerId) {
        return offerService.accept(id, offerId);
    }

    @GetMapping("/nearby")
    @PreAuthorize("hasRole('ADMIN')")
    public List<NearbyRider> nearby(@RequestParam("lat") double lat,
                                    @RequestParam("lng") double lng,
                                    @RequestParam(name = "radius_km", defaultValue = "5") double radiusKm) {
        boolean valid = Math.abs(lat) <= 85 && Math.abs(lng) <= 180 && radiusKm > 0 && radiusKm <= 50;
        if (!valid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "lat, lng or radius_km is out of range");
        }
        return locationService.findNearest(lat, lng, radiusKm, MAX_NEARBY);
    }
}
