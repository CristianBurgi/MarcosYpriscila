package com.tuapp.eventfoto.organizer;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * "Tu marca" en Mis eventos: logo y link del socio. Es de la cuenta, no de un evento: el organizer_id sale del
 * principal autenticado, nunca de la request (ver AdminRouteExceptions). Si la cuenta no es socia, 400.
 */
@RestController
@RequestMapping("/api/v1/admin/brand")
@RequiredArgsConstructor
public class AdminPartnerBrandController {

    private final PartnerBrandService partnerBrandService;

    public record LinkRequest(String link) {
    }

    /** POST .../logo   multipart "file" (PNG o JPG, hasta 2 MB). */
    @PostMapping("/logo")
    public PartnerBrandService.View uploadLogo(@AuthenticationPrincipal UUID organizerId, @RequestParam("file") MultipartFile file) {
        return partnerBrandService.replaceLogo(organizerId, file);
    }

    @DeleteMapping("/logo")
    public PartnerBrandService.View removeLogo(@AuthenticationPrincipal UUID organizerId) {
        return partnerBrandService.removeLogo(organizerId);
    }

    @PutMapping("/link")
    public PartnerBrandService.View updateLink(@AuthenticationPrincipal UUID organizerId, @RequestBody LinkRequest request) {
        return partnerBrandService.updateLink(organizerId, request.link());
    }
}
