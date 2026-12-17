package com.tuapp.eventfoto.organizer;

import com.tuapp.eventfoto.common.exception.FileTooLargeException;
import com.tuapp.eventfoto.common.exception.InvalidEventSettingsException;
import com.tuapp.eventfoto.common.exception.InvalidFileFormatException;
import com.tuapp.eventfoto.common.exception.ResourceNotFoundException;
import com.tuapp.eventfoto.event.Event;
import com.tuapp.eventfoto.storage.StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

/**
 * Marca del socio (fotógrafo o salón que revende EventFoto): el superadmin activa la cuenta como socio y el socio sube
 * su logo y un link. Se muestran, discretos, en la pantalla en vivo y en el menú de invitados de cada evento suyo
 * que no la haya apagado.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PartnerBrandService {

    static final long MAX_LOGO_BYTES = 2 * 1024 * 1024;
    /** Tope antes de decodificar: un PNG chico en bytes puede ocupar gigas en memoria. */
    static final int MAX_SOURCE_SIDE = 4000;
    /** El logo se muestra a ~40 px de alto; esto alcanza para pantallas 4K. */
    static final int MAX_WIDTH = 800;
    static final int MAX_HEIGHT = 400;
    private static final String CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final OrganizerRepository organizerRepository;
    private final StorageService storageService;

    /** Lo que ve el socio en su panel. */
    public record View(boolean partner, String logoUrl, String link) {
    }

    /** Lo que reciben las páginas del evento: los dos null si no hay marca para mostrar. */
    public record PublicBrand(String logoUrl, String link) {
        public static final PublicBrand NONE = new PublicBrand(null, null);
    }

    @Transactional(readOnly = true)
    public View view(UUID organizerId) {
        Organizer o = find(organizerId);
        return new View(o.isPartner(), url(o.getPartnerLogoKey()), o.getPartnerLink());
    }

    /** Para la respuesta pública del evento. Llamar dentro de una transacción (el organizador es LAZY). */
    public PublicBrand publicBrandOf(Event event) {
        Organizer o = event.getOrganizer();
        if (!event.isShowPartnerBrand() || !o.isPartner() || o.getPartnerLogoKey() == null) {
            return PublicBrand.NONE;
        }
        return new PublicBrand(url(o.getPartnerLogoKey()), o.getPartnerLink());
    }

    /** Superadmin. Apagarlo no borra el logo: si se vuelve a activar, aparece de nuevo. */
    @Transactional
    public View setPartner(UUID organizerId, boolean partner) {
        Organizer o = find(organizerId);
        o.setPartner(partner);
        return view(organizerRepository.save(o).getId());
    }

    @Transactional
    public View replaceLogo(UUID organizerId, MultipartFile file) {
        Organizer o = findPartner(organizerId);
        byte[] png = toPng(file);
        String key = "partners/" + organizerId + "/" + UUID.randomUUID() + ".png";
        storageService.uploadBytes(key, png, "image/png", CACHE_CONTROL);
        String old = o.getPartnerLogoKey();
        o.setPartnerLogoKey(key);
        organizerRepository.save(o);
        deleteQuietly(organizerId, old);
        return view(organizerId);
    }

    @Transactional
    public View removeLogo(UUID organizerId) {
        Organizer o = findPartner(organizerId);
        String old = o.getPartnerLogoKey();
        o.setPartnerLogoKey(null);
        organizerRepository.save(o);
        deleteQuietly(organizerId, old);
        return view(organizerId);
    }

    /** Vacío = sin link. Si no trae esquema se asume https ("instagram.com/estudio"). */
    @Transactional
    public View updateLink(UUID organizerId, String link) {
        Organizer o = findPartner(organizerId);
        o.setPartnerLink(normalizeLink(link));
        organizerRepository.save(o);
        return view(organizerId);
    }

    static String normalizeLink(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String link = raw.trim();
        if (!link.matches("(?i)^https?://.*")) {
            link = "https://" + link;
        }
        try {
            URI uri = new URI(link);
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            if (link.length() > 255 || uri.getHost() == null || !uri.getHost().contains(".")
                    || !(scheme.equals("http") || scheme.equals("https"))) {
                throw new InvalidEventSettingsException("Revisá el link: tiene que ser una dirección web, por ejemplo instagram.com/tuestudio.");
            }
            return link;
        } catch (Exception e) {
            if (e instanceof InvalidEventSettingsException ies) throw ies;
            throw new InvalidEventSettingsException("Revisá el link: tiene que ser una dirección web, por ejemplo instagram.com/tuestudio.");
        }
    }

    /** PNG o JPG de entrada; sale un PNG nuevo (sin metadatos, con transparencia) que entra en 800x400. */
    static byte[] toPng(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidFileFormatException("El archivo enviado está vacío.");
        }
        if (file.getSize() > MAX_LOGO_BYTES) {
            throw new FileTooLargeException("El logo no puede superar los 2 MB.");
        }
        BufferedImage source;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(file.getBytes()))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                throw new InvalidFileFormatException("El logo tiene que ser PNG o JPG.");
            }
            ImageReader reader = readers.next();
            String format = reader.getFormatName().toLowerCase(Locale.ROOT);
            if (!format.equals("png") && !format.equals("jpeg")) {
                throw new InvalidFileFormatException("El logo tiene que ser PNG o JPG.");
            }
            try {
                reader.setInput(in);
                if (reader.getWidth(0) > MAX_SOURCE_SIDE || reader.getHeight(0) > MAX_SOURCE_SIDE) {
                    throw new InvalidFileFormatException("El logo es demasiado grande: usá uno de hasta 4000 píxeles por lado.");
                }
                source = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new InvalidFileFormatException("No pudimos leer el logo. Probá con otro archivo PNG o JPG.");
        }

        double scale = Math.min(1.0, Math.min((double) MAX_WIDTH / source.getWidth(), (double) MAX_HEIGHT / source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        var g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, w, h, null);
        g.dispose();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            ImageIO.write(out, "png", bytes);
        } catch (IOException e) {
            throw new InvalidFileFormatException("No pudimos procesar el logo. Probá con otro archivo.");
        }
        return bytes.toByteArray();
    }

    private Organizer find(UUID organizerId) {
        return organizerRepository.findById(organizerId)
                .orElseThrow(() -> new ResourceNotFoundException("Cuenta no encontrada."));
    }

    private Organizer findPartner(UUID organizerId) {
        Organizer o = find(organizerId);
        if (!o.isPartner()) {
            throw new InvalidEventSettingsException("La marca propia no está activada en tu cuenta.");
        }
        return o;
    }

    private String url(String key) {
        return key == null ? null : storageService.generatePublicUrl(key);
    }

    private void deleteQuietly(UUID organizerId, String key) {
        if (key == null || !key.startsWith("partners/" + organizerId + "/")) {
            return;
        }
        try {
            storageService.deleteFile(key);
        } catch (Exception e) {
            log.warn("No se pudo borrar el logo anterior '{}': {}", key, e.getMessage());
        }
    }
}
