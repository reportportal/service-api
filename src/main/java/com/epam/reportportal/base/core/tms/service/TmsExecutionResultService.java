package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkParams;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import org.springframework.web.multipart.MultipartFile;

/**
 * Operations an external system (e.g. a device cloud) performs on one manual test case execution through a signed
 * link. Every method verifies the link first and re-checks that its issuer is still enabled and may edit the project.
 */
public interface TmsExecutionResultService {

  /**
   * Uploads an evidence file for an execution.
   *
   * @param projectKey  the project key from the link
   * @param launchId    the manual launch ID
   * @param executionId the test case execution ID
   * @param link        the query parameters of the signed link
   * @param file        the file to upload
   * @return the created attachment
   */
  UploadAttachmentRS uploadAttachment(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link, MultipartFile file);

  /**
   * Reads the test case and the current result of an execution.
   *
   * @param projectKey  the project key from the link
   * @param launchId    the manual launch ID
   * @param executionId the test case execution ID
   * @param link        the query parameters of the signed link
   * @return the test case data, status, finish time, comment and attachments
   */
  TmsExecutionResultRS getResult(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link);

  /**
   * Sets the final result of an execution. Only PASSED, FAILED and SKIPPED are accepted. If the request carries a
   * comment text it replaces the previous one; the attachments of the request are added to the ones already attached.
   *
   * @param projectKey  the project key from the link
   * @param launchId    the manual launch ID
   * @param executionId the test case execution ID
   * @param link        the query parameters of the signed link
   * @param request     the requested status and comment
   * @return the updated execution
   */
  TmsTestCaseExecutionRS patchResult(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link, TmsTestCaseExecutionRQ request);
}
