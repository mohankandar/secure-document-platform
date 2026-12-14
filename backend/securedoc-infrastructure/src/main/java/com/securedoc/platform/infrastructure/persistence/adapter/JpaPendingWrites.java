package com.securedoc.platform.infrastructure.persistence.adapter;

import com.securedoc.platform.application.port.out.PendingWrites;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Task 0104: flushes the JPA session when a transaction is running; outside one there is nothing held back. */
@Component
public class JpaPendingWrites implements PendingWrites {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void flush() {
        if (TransactionSynchronizationManager.isActualTransactionActive() && entityManager.isJoinedToTransaction()) {
            entityManager.flush();
        }
    }
}
