package com.securedoc.platform.application.find;

import com.securedoc.platform.domain.identity.TenantId;

/** Tells what would search one of the entity's documents now: the engines and the settings in force. */
@FunctionalInterface
public interface SearchRecordSource {

    SearchRecord now(TenantId tenant);
}
