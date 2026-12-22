package com.bodeul.core.place;

import java.util.List;

import com.bodeul.core.auth.AppUserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("(local | preview) & !production")
class VisitPlaceController {
    private final KakaoLocalPlaceSearchService service;

    VisitPlaceController(KakaoLocalPlaceSearchService service) {
        this.service = service;
    }

    @PostMapping(value = "/api/places/visit", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result> search(@AuthenticationPrincipal AppUserRepository.AppUser user,
            @RequestBody VisitPlaceQuery request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Result(service.searchVisit(user.id(), request), VisitPlaceQuery.RADIUS_METERS));
    }

    private record Result(List<PlaceSearchResult> places, int radiusMeters) { }
}
