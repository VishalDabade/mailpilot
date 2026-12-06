package com.mailpilot.identity.access.application;

import java.util.List;
import java.util.UUID;

/** Authorisation part of an access token (plan 9.2): sorted for stable, comparable tokens. */
public record AccessClaims(
        List<String> roles, List<String> permissions, List<String> permissionScopes, List<UUID> workspaces) {}
