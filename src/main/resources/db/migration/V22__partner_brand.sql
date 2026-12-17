-- Marca del socio (fotógrafo o salón que revende EventFoto): el superadmin activa "partner" en la cuenta y el socio
-- sube su logo (PNG, se conserva la transparencia) y un link. Cada evento puede ocultarla (show_partner_brand).
-- partner_logo_key: partners/{organizerId}/{uuid}.png o NULL.
ALTER TABLE organizer ADD COLUMN partner BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organizer ADD COLUMN partner_logo_key VARCHAR(255) NULL;
ALTER TABLE organizer ADD COLUMN partner_link VARCHAR(255) NULL;

ALTER TABLE events ADD COLUMN show_partner_brand BOOLEAN NOT NULL DEFAULT TRUE;
