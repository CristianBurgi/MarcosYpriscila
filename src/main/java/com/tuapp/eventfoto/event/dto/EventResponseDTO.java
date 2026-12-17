package com.tuapp.eventfoto.event.dto;

import com.tuapp.eventfoto.event.Event;
import com.tuapp.eventfoto.event.UploadWindow;
import com.tuapp.eventfoto.organizer.PartnerBrandService;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * uploadStatus: estado de la ventana de escritura de invitados ahora mismo (OPEN, NOT_READY, NOT_OPEN, CLOSED,
 * CLOSED_BY_ORGANIZER). uploadMessage / guestbookMessage: el texto para el invitado en upload.html y en el libro de
 * visitas, o null si está abierta. partnerLogoUrl / partnerLink: la marca del socio para la pantalla y el menú, o
 * null si no hay que mostrarla.
 */
public record EventResponseDTO(
    UUID id,
    String name,
    String slug,
    LocalDate eventDate,
    boolean isActive,
    Instant createdAt,
    UploadWindow.Status uploadStatus,
    String uploadMessage,
    String guestbookMessage,
    String partnerLogoUrl,
    String partnerLink
) {
    public static EventResponseDTO fromEntity(Event event, UploadWindow window, PartnerBrandService.PublicBrand brand) {
        return new EventResponseDTO(
            event.getId(),
            event.getName(),
            event.getSlug(),
            event.getEventDate(),
            event.isActive(),
            event.getCreatedAt(),
            window.status(event),
            window.closedMessage(event, UploadWindow.GuestWrite.PHOTO_START),
            window.closedMessage(event, UploadWindow.GuestWrite.MESSAGE),
            brand.logoUrl(),
            brand.link()
        );
    }
}
