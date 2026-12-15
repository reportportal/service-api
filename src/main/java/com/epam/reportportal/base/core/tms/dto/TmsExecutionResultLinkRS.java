package com.epam.reportportal.base.core.tms.dto;

import java.time.Instant;
import java.util.List;

/**
 * Everything an external system needs to show a manual test and write its result back.
 *
 * @param projectKey    project key
 * @param launchId      manual launch ID
 * @param executionId   test case execution ID (stable across retries)
 * @param attachmentUrl signed URL for {@code POST} multipart upload (field {@code file}); returns an attachment ID
 * @param resultUrl     signed URL for {@code PATCH} with the execution status and comment/attachments
 * @param expiresAt     moment both URLs stop working
 * @param steps         scenario steps in order; empty for a text scenario
 */
public record TmsExecutionResultLinkRS(String projectKey, Long launchId, Long executionId,
                                       String attachmentUrl, String resultUrl, Instant expiresAt,
                                       List<TmsExecutionResultStepRS> steps) {

}
