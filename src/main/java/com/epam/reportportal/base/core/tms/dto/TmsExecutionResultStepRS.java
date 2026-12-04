package com.epam.reportportal.base.core.tms.dto;

/**
 * A manual scenario step shown to the tester in an external system.
 *
 * @param id             ID of the step execution. Stable for the lifetime of the test case execution (it does not change
 *                       when the execution is retried, unlike the underlying test item ID). May be {@code null} for a
 *                       scenario step that has no execution record.
 * @param order          1-based position of the step in the scenario
 * @param instructions   what to do
 * @param expectedResult what should happen
 */
public record TmsExecutionResultStepRS(Long id, int order, String instructions,
                                       String expectedResult) {

}
