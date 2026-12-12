package com.securedoc.platform.infrastructure.intake.polling;

import com.documentplatform.integration.IntegrationCode;
import com.documentplatform.integration.config.Limits;
import com.documentplatform.integration.config.SignIn;
import com.documentplatform.integration.signin.ClientCredentialsTokens;
import com.documentplatform.notifications.secret.Secret;
import com.documentplatform.notifications.secret.SecretRef;
import com.documentplatform.outbound.Outbound;
import com.securedoc.platform.domain.integration.DestinationSettings;
import com.securedoc.platform.domain.integration.IntegrationConnection;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Task 0309: OAuth 2.0 client credentials for a polling source, through platform-core's generic token client (the
 * one the document store uses). The token address, client ID, scope and audience are the connection's destination
 * settings; the client secret is the connection's secret, read by the app's rule at each use and never kept here.
 * Token requests go through the app's {@link Outbound}, so the address guard, proxy and private CA apply. A token is
 * held until shortly before it expires; any change to the connection (a new configuration version) drops it.
 *
 * <p>Failures carry platform-core's code only (never the reply, the token or the secret).
 */
public final class PollingTokens {

    /** Why no token: {@code unavailable} is worth another try later; otherwise the sign-in is refused. */
    public record Failure(IntegrationCode code, boolean unavailable) {}

    public static final class NoToken extends RuntimeException {
        private final transient Failure failure;

        NoToken(Failure failure) {
            super(failure.code().name(), null, false, false);
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }

    private final ClientCredentialsTokens tokens;

    public PollingTokens(Outbound outbound, Clock clock) {
        this(new ClientCredentialsTokens(Objects.requireNonNull(outbound), Objects.requireNonNull(clock)));
    }

    PollingTokens(ClientCredentialsTokens tokens) {
        this.tokens = Objects.requireNonNull(tokens);
    }

    /** A valid access token for {@code connection}; {@code secret} is its client secret, read just now. */
    public String bearer(IntegrationConnection connection, String secret) {
        SignIn.OAuth2ClientCredentials client = client(connection);
        SecretRef ref = client.credential();
        ClientCredentialsTokens.Fetch f = tokens.token(client,
                r -> ref.equals(r) ? Optional.of(Secret.of(secret)) : Optional.empty(),
                limits(connection), true);
        if (f.ok()) return f.token().reveal();
        throw new NoToken(new Failure(f.failure(), unavailable(f.failure())));
    }

    /** The source refused the token (401): the held one is dropped, so the next attempt fetches a new one. */
    public void refused(IntegrationConnection connection) {
        tokens.invalidate(client(connection));
    }

    static SignIn.OAuth2ClientCredentials client(IntegrationConnection c) {
        DestinationSettings d = c.destination();
        if (d == null || d.tokenAddress() == null || d.clientId() == null) {
            throw new NoToken(new Failure(IntegrationCode.INT_CONFIG_INVALID, false));
        }
        // One reference per connection and configuration version: a changed connection never reuses a held token.
        SecretRef ref = SecretRef.of("lexavault-polling/" + c.id().value() + "/v" + c.configurationVersion());
        SignIn.OAuth2ClientCredentials s = SignIn.OAuth2ClientCredentials.secret(
                URI.create(d.tokenAddress()), d.clientId(), ref, d.scope());
        if (d.audience() != null) s = s.withAudience(d.audience());
        if (d.clientSecretBasic()) s = s.withClientAuth(SignIn.OAuth2ClientCredentials.ClientAuth.BASIC);
        return s;
    }

    private static Limits limits(IntegrationConnection c) {
        return Limits.DEFAULT.withReadTimeout(Duration.ofSeconds(c.timeoutSeconds()));
    }

    private static boolean unavailable(IntegrationCode code) {
        return code == IntegrationCode.INT_TOKEN_UNREACHABLE;
    }
}
