package com.tproject.workshop.integration.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tproject.workshop.integration.support.AbstractIntegrationTest;
import com.tproject.workshop.model.ApiKey;
import com.tproject.workshop.repository.ApiKeyRepository;
import com.tproject.workshop.support.fixtures.IntegrationFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class ApiKeyTokenVersionIT extends AbstractIntegrationTest {

    @Autowired private ApiKeyRepository apiKeyRepository;

    @Autowired private TransactionTemplate transactionTemplate;

    @Autowired private ApplicationContext context;

    private long apiKeyId;

    @BeforeEach
    void seedApiKey() {
        apiKeyId = new IntegrationFixtures(jdbcTemplate, context).adminApiKey();
    }

    @Test
    @DisplayName("incrementAndGetTokenVersion returns 1 then 2 via native UPDATE ... RETURNING")
    void shouldIncrementAndReturnNewTokenVersion() {
        assertThat(currentTokenVersion()).isZero();

        Long first =
                transactionTemplate.execute(
                        status -> apiKeyRepository.incrementAndGetTokenVersion(apiKeyId));
        Long second =
                transactionTemplate.execute(
                        status -> apiKeyRepository.incrementAndGetTokenVersion(apiKeyId));

        assertThat(first).isEqualTo(1L);
        assertThat(second).isEqualTo(2L);
        assertThat(currentTokenVersion()).isEqualTo(2L);
    }

    @Test
    @DisplayName("incrementAndGetTokenVersion requires a caller transaction")
    void shouldRequireTransaction() {
        assertThatThrownBy(() -> apiKeyRepository.incrementAndGetTokenVersion(apiKeyId))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(currentTokenVersion()).isZero();
    }

    @Test
    @DisplayName("Saving a stale ApiKey entity never rolls token_version back")
    void shouldNotOverwriteTokenVersionFromStaleEntity() {
        ApiKey stale = apiKeyRepository.findById(apiKeyId).orElseThrow();
        assertThat(stale.getTokenVersion()).isZero();

        transactionTemplate.execute(
                status -> apiKeyRepository.incrementAndGetTokenVersion(apiKeyId));

        stale.setDescription("touched");
        apiKeyRepository.save(stale);

        assertThat(currentTokenVersion()).isEqualTo(1L);
    }

    private long currentTokenVersion() {
        return jdbcTemplate.queryForObject(
                "SELECT token_version FROM api_keys WHERE id = ?", Long.class, apiKeyId);
    }
}
