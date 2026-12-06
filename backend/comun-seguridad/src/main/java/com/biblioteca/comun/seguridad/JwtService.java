package com.biblioteca.comun.seguridad;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Emite y valida JWT HS256 firmados con {@code seguridad.jwt.secret} (Nimbus de Spring Security). */
public class JwtService {

    /** Longitud mínima del secreto HS256 (256 bits). */
    public static final int LONGITUD_MINIMA_SECRETO = 32;

    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Duration expiracion;
    private final String emisor;
    private final Clock clock;

    public JwtService(SeguridadProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public JwtService(SeguridadProperties properties, Clock clock) {
        SeguridadProperties.Jwt jwt = properties.getJwt();
        String secreto = jwt.getSecret();
        if (secreto == null || secreto.getBytes(StandardCharsets.UTF_8).length < LONGITUD_MINIMA_SECRETO) {
            throw new IllegalStateException("seguridad.jwt.secret (JWT_SECRET) debe tener al menos "
                + LONGITUD_MINIMA_SECRETO + " bytes.");
        }
        if (jwt.getExpiracion() == null || jwt.getExpiracion().isNegative() || jwt.getExpiracion().isZero()) {
            throw new IllegalStateException("seguridad.jwt.expiracion debe ser positiva.");
        }
        SecretKey clave = new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(clave));
        this.decoder = NimbusJwtDecoder.withSecretKey(clave).macAlgorithm(MacAlgorithm.HS256).build();
        JwtTimestampValidator tiempo = new JwtTimestampValidator(Duration.ZERO);
        tiempo.setClock(clock);
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(tiempo,
            new JwtIssuerValidator(jwt.getEmisor())));
        this.expiracion = jwt.getExpiracion();
        this.emisor = jwt.getEmisor();
        this.clock = clock;
    }

    /** Validez configurada de los tokens emitidos. */
    public Duration expiracion() {
        return expiracion;
    }

    /** Emite un token para el usuario con sub = id, email, nombre, rol, iat, exp, iss y jti. */
    public String emitir(UsuarioAutenticado usuario) {
        Instant ahora = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(emisor)
            .subject(Long.toString(usuario.getId()))
            .id(UUID.randomUUID().toString())
            .issuedAt(ahora)
            .expiresAt(ahora.plus(expiracion))
            .claim("email", usuario.getEmail())
            .claim("nombre", usuario.getNombre())
            .claim("rol", usuario.getRol())
            .build();
        JwsHeader cabecera = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }

    /** Valida firma, emisor y caducidad; vacío si el token no es válido o le faltan claims. */
    public Optional<TokenValidado> validar(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Jwt jwt = decoder.decode(token);
            long id = Long.parseLong(jwt.getSubject());
            String email = jwt.getClaimAsString("email");
            String nombre = jwt.getClaimAsString("nombre");
            String rol = jwt.getClaimAsString("rol");
            if (id <= 0 || email == null || nombre == null || rol == null || rol.isBlank()
                || jwt.getId() == null || jwt.getExpiresAt() == null) {
                return Optional.empty();
            }
            return Optional.of(new TokenValidado(new UsuarioToken(id, email, nombre, rol),
                jwt.getId(), jwt.getExpiresAt()));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
