package com.tuapp.eventfoto.organizer;

import com.tuapp.eventfoto.common.config.JwtAuthenticationFilter;
import com.tuapp.eventfoto.common.config.JwtTokenProvider;
import com.tuapp.eventfoto.common.exception.InvalidEventSettingsException;
import com.tuapp.eventfoto.event.Event;
import com.tuapp.eventfoto.event.EventOrigin;
import com.tuapp.eventfoto.event.EventRepository;
import com.tuapp.eventfoto.event.UploadWindow;
import com.tuapp.eventfoto.photo.PhotoRepository;
import com.tuapp.eventfoto.storage.StorageService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Marca del socio: la activa el superadmin, el socio sube logo y link, y el evento la muestra o la oculta. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PartnerBrandTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private EventRepository eventRepository;
    @Autowired private OrganizerRepository organizerRepository;
    @Autowired private PhotoRepository photoRepository;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @MockBean private StorageService storageService;

    private Organizer organizer;
    private Event event;
    private Cookie owner;

    @BeforeEach
    void setUp() {
        cleanUp();
        when(storageService.generatePublicUrl(anyString())).thenAnswer(inv -> "/uploads/" + inv.getArgument(0));
        organizer = organizerRepository.save(Organizer.builder().email("socio@test.com").build());
        event = eventRepository.save(Event.builder().organizer(organizer).name("Boda").slug("boda-socio-k7m2xq9p")
                .eventDate(LocalDate.now(UploadWindow.ZONE)).wizardCompletedAt(Instant.now())
                .isActive(true).origin(EventOrigin.PAID).build());
        owner = new Cookie(JwtAuthenticationFilter.ORGANIZER_COOKIE_NAME,
                jwtTokenProvider.generateOrganizerToken(organizer.getId(), organizer.getEmail(), organizer.getTokenVersion()));
    }

    @AfterEach
    void cleanUp() {
        photoRepository.deleteAll();
        eventRepository.deleteAll();
        organizerRepository.deleteAll();
    }

    private ResultActions setPartner(boolean enabled) throws Exception {
        Cookie superadmin = new Cookie(JwtAuthenticationFilter.SUPERADMIN_COOKIE_NAME,
                jwtTokenProvider.generateSuperadminToken("superadmin@boda.com"));
        return mockMvc.perform(post("/api/v1/superadmin/organizers/" + organizer.getId() + "/partner").cookie(superadmin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":" + enabled + "}"));
    }

    private ResultActions uploadLogo(byte[] bytes) throws Exception {
        return mockMvc.perform(multipart("/api/v1/admin/brand/logo")
                .file(new MockMultipartFile("file", "logo.png", "image/png", bytes)).cookie(owner));
    }

    private ResultActions publicEvent() throws Exception {
        return mockMvc.perform(get("/api/v1/events/" + event.getSlug()));
    }

    private static byte[] transparentPng(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setColor(new Color(30, 40, 70));
        g.fillOval(0, 0, w / 2, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("Sin ser socio no se puede subir el logo y el evento no muestra marca")
    void notAPartner() throws Exception {
        uploadLogo(transparentPng(200, 100)).andExpect(status().isBadRequest());
        publicEvent().andExpect(status().isOk()).andExpect(jsonPath("$.partnerLogoUrl").doesNotExist());
        verify(storageService, never()).uploadBytes(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Socio: el logo se guarda como PNG con transparencia, achicado, y el evento lo muestra con el link")
    void partnerLogoShowsOnTheEvent() throws Exception {
        setPartner(true).andExpect(status().isOk()).andExpect(jsonPath("$.partner").value(true));

        uploadLogo(transparentPng(2000, 500)).andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").value(org.hamcrest.Matchers.startsWith("/uploads/partners/" + organizer.getId() + "/")));
        ArgumentCaptor<byte[]> stored = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storageService).uploadBytes(key.capture(), stored.capture(), eq("image/png"), anyString());
        assertThat(key.getValue()).matches("partners/" + organizer.getId() + "/[0-9a-f-]{36}\\.png");
        BufferedImage png = ImageIO.read(new ByteArrayInputStream(stored.getValue()));
        assertThat(png.getWidth()).isEqualTo(800);
        assertThat(png.getHeight()).isEqualTo(200);
        assertThat(png.getColorModel().hasAlpha()).isTrue();
        assertThat(png.getRGB(799, 199) >>> 24).as("el fondo sigue transparente").isZero();

        mockMvc.perform(put("/api/v1/admin/brand/link").cookie(owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"link\":\"instagram.com/estudio\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.link").value("https://instagram.com/estudio"));

        publicEvent().andExpect(jsonPath("$.partnerLogoUrl").value("/uploads/" + key.getValue()))
                .andExpect(jsonPath("$.partnerLink").value("https://instagram.com/estudio"));

        // Ocultarla en este evento
        mockMvc.perform(put("/api/v1/admin/events/" + event.getSlug() + "/branding/partner").cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"show\":false}")).andExpect(status().isOk());
        publicEvent().andExpect(jsonPath("$.partnerLogoUrl").doesNotExist());

        // Volver a mostrarla y que el superadmin le quite el socio: tampoco se ve, pero el logo no se borra
        mockMvc.perform(put("/api/v1/admin/events/" + event.getSlug() + "/branding/partner").cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"show\":true}")).andExpect(status().isOk());
        setPartner(false).andExpect(status().isOk());
        publicEvent().andExpect(jsonPath("$.partnerLogoUrl").doesNotExist());
        verify(storageService, never()).deleteFile(anyString());
    }

    @Test
    @DisplayName("Reemplazar el logo borra el anterior; quitarlo también")
    void replacingDeletesTheOldLogo() throws Exception {
        setPartner(true);
        uploadLogo(transparentPng(300, 100)).andExpect(status().isOk());
        String first = organizerRepository.findById(organizer.getId()).orElseThrow().getPartnerLogoKey();
        uploadLogo(transparentPng(300, 100)).andExpect(status().isOk());
        verify(storageService).deleteFile(first);
        String second = organizerRepository.findById(organizer.getId()).orElseThrow().getPartnerLogoKey();
        mockMvc.perform(delete("/api/v1/admin/brand/logo").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.logoUrl").doesNotExist());
        verify(storageService).deleteFile(second);
    }

    @Test
    @DisplayName("Lo que no es una imagen PNG/JPG se rechaza")
    void rejectsNonImages() throws Exception {
        setPartner(true);
        uploadLogo("<svg onload=alert(1)>".getBytes()).andExpect(status().isBadRequest());
        verify(storageService, never()).uploadBytes(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Panel: \"Tu marca\" y el interruptor del evento aparecen solo si la cuenta es socia")
    void panelShowsTheBrandCardOnlyToPartners() throws Exception {
        mockMvc.perform(get("/admin/eventos").cookie(owner)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Tu marca"))));
        mockMvc.perform(get("/admin/eventos/" + event.getSlug()).cookie(owner)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("id=\"partnerBrandToggle\""))));
        setPartner(true);
        mockMvc.perform(get("/admin/eventos").cookie(owner)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Tu marca")));
        mockMvc.perform(get("/admin/eventos/" + event.getSlug()).cookie(owner)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("accent-color: #D9C29A;\" checked=\"checked\"")));
    }

    @Test
    @DisplayName("Link: se acepta una dirección web; lo demás no")
    void linkValidation() {
        assertThat(PartnerBrandService.normalizeLink("  ")).isNull();
        assertThat(PartnerBrandService.normalizeLink("http://estudio.com.ar")).isEqualTo("http://estudio.com.ar");
        assertThat(PartnerBrandService.normalizeLink("wa.me/5493810000000")).isEqualTo("https://wa.me/5493810000000");
        for (String bad : new String[]{"javascript:alert(1)", "ftp://x.com", "hola", "https://", "data:text/html,x"}) {
            assertThatThrownBy(() -> PartnerBrandService.normalizeLink(bad)).as(bad).isInstanceOf(InvalidEventSettingsException.class);
        }
    }
}
