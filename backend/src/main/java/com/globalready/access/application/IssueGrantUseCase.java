package com.globalready.access.application;

import com.globalready.access.domain.IssuedAccessGrant;

/**
 * Issues an unbound anonymous access grant. The raw bearer token is returned
 * exactly once here and never persisted, logged, or echoed again.
 */
public interface IssueGrantUseCase {

    IssuedAccessGrant issue();
}
