package com.mailpilot.common.test.db;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Skips (not fails) PostgreSQL integration tests on machines with neither a configured server nor Docker. */
public class PostgresAvailableCondition implements ExecutionCondition {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        return PostgresTestDatabase.isAvailable()
                ? ConditionEvaluationResult.enabled("PostgreSQL available")
                : ConditionEvaluationResult.disabled("No PostgreSQL: set MAILPILOT_TEST_DB_URL or start Docker");
    }
}
