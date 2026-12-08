package com.epam.reportportal.base.core.tms.controller.integration;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.auth.OAuthHelper;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsAttachmentRepository;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

class TmsAttachmentIntegrationTest extends BaseMvcTest {

  private static final String SUPERADMIN_PROJECT_KEY = "superadmin_personal";

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Autowired
  private OAuthHelper oAuthHelper;

  @Autowired
  private TmsAttachmentRepository tmsAttachmentRepository;

  @PersistenceContext
  private EntityManager entityManager;

  @Test
  void uploadTmsAttachment_ShouldUploadSuccessfully_WhenValidFile() throws Exception {
    // Given valid file to upload
    var file = new MockMultipartFile(
        "file",
        "test-attachment.pdf",
        "application/pdf",
        "test attachment content".getBytes()
    );

    // When uploading attachment
    var result = mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/upload")
                .file(file)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(content().contentType(APPLICATION_JSON))
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.fileName").value("test-attachment.pdf"))
        .andReturn();

    // Then verify response and database state
    var responseBody = result.getResponse().getContentAsString();
    var uploadResponse = mapper.readValue(responseBody, UploadAttachmentRS.class);

    assertNotNull(uploadResponse.getId());
    assertEquals("test-attachment.pdf", uploadResponse.getFileName());

    var attachment = tmsAttachmentRepository.findById(uploadResponse.getId());
    assertTrue(attachment.isPresent());
    assertEquals("test-attachment.pdf", attachment.get().getFileName());
    assertEquals("application/pdf", attachment.get().getFileType());
    assertNotNull(attachment.get().getExpiresAt()); // Should have TTL set
  }

  @Test
  void uploadTmsAttachment_ShouldReturnBadRequest_WhenEmptyFile() throws Exception {
    // Given empty file
    var emptyFile = new MockMultipartFile(
        "file",
        "empty.txt",
        "text/plain",
        new byte[0]
    );

    // When uploading empty file
    mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/upload")
                .file(emptyFile)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void downloadTmsAttachment_ShouldDownloadSuccessfully_WhenAttachmentExists() throws Exception {
    // Given uploaded attachment
    var uploadResponse = uploadTestAttachment("download-test.txt", "text/plain");

    // When downloading the attachment
    mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/" + uploadResponse.getId())
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"download-test.txt\"; filename*=UTF-8''download-test.txt"))
        .andExpect(header().string("Content-Type", "text/plain"));
  }

  @Test
  void downloadTmsAttachment_ShouldReturnNotFound_WhenAttachmentDoesNotExist() throws Exception {
    // When downloading non-existent attachment
    mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/999999")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void deleteTmsAttachment_ShouldDeleteSuccessfully_WhenAttachmentExists() throws Exception {
    // Given uploaded attachment
    var uploadResponse = uploadTestAttachment("delete-test.txt", "text/plain");

    // When deleting the attachment
    mockMvc.perform(
            delete(
                "/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/" + uploadResponse.getId())
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value(
            "Attachment with ID = '" + uploadResponse.getId() + "' successfully deleted."));

    // Then attachment should be deleted from database
    var deletedAttachment = tmsAttachmentRepository.findById(uploadResponse.getId());
    assertFalse(deletedAttachment.isPresent());
  }

  @Test
  void deleteTmsAttachment_ShouldReturnNotFound_WhenAttachmentDoesNotExist() throws Exception {
    // When deleting non-existent attachment
    mockMvc.perform(
            delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/999999")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void uploadedAttachment_ShouldHaveTtlSet_WhenNotUsedInTestCase() throws Exception {
    // Given uploaded attachment not used in any test case
    var uploadResponse = uploadTestAttachment("ttl-test.txt", "text/plain");

    // Then verify attachment has a TTL set
    var attachment = tmsAttachmentRepository.findById(uploadResponse.getId());
    assertTrue(attachment.isPresent());
    assertNotNull(attachment.get().getExpiresAt());
    assertTrue(attachment.get().getExpiresAt().isAfter(Instant.now()));
  }

  @Test
  void uploadMultipleAttachmentTypes_ShouldSupportDifferentFileTypes() throws Exception {
    // Given different file types
    var testFiles = List.of(
        new Object[]{"image.png", "image/png"},
        new Object[]{"document.pdf", "application/pdf"},
        new Object[]{"spreadsheet.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"},
        new Object[]{"text.txt", "text/plain"},
        new Object[]{"archive.zip", "application/zip"}
    );

    for (var fileData : testFiles) {
      var fileName = (String) fileData[0];
      var contentType = (String) fileData[1];

      // When uploading different file types
      var uploadResponse = uploadTestAttachment(fileName, contentType);

      // Then verify each file is uploaded correctly
      assertNotNull(uploadResponse.getId());
      assertEquals(fileName, uploadResponse.getFileName());

      var attachment = tmsAttachmentRepository.findById(uploadResponse.getId());
      assertTrue(attachment.isPresent());
      assertEquals(contentType, attachment.get().getFileType());
    }
  }

  @Test
  void uploadLargeAttachment_ShouldHandleLargeFiles() throws Exception {
    // Given large file (1MB)
    var largeContent = new byte[1024 * 1024];
    var largeFile = new MockMultipartFile(
        "file",
        "large-document.pdf",
        "application/pdf",
        largeContent
    );

    // When uploading large file
    var result = mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/upload")
                .file(largeFile)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fileName").value("large-document.pdf"))
        .andReturn();

    // Then verify large file is stored correctly
    var uploadResponse = mapper.readValue(result.getResponse().getContentAsString(),
        UploadAttachmentRS.class);

    var attachment = tmsAttachmentRepository.findById(uploadResponse.getId());
    assertTrue(attachment.isPresent());
    assertEquals(1024 * 1024, attachment.get().getFileSize());
  }

  @Test
  void uploadAttachmentWithSpecialCharacters_ShouldPreserveFileName() throws Exception {
    // Given file with special characters in name
    var specialFileName = "test file with spaces & symbols (1).txt";
    var file = new MockMultipartFile(
        "file",
        specialFileName,
        "text/plain",
        "content with special chars".getBytes()
    );

    // When uploading file with special characters
    var result = mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/upload")
                .file(file)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fileName").value(specialFileName))
        .andReturn();

    // Then verify special characters are preserved
    var uploadResponse = mapper.readValue(result.getResponse().getContentAsString(),
        UploadAttachmentRS.class);

    var attachment = tmsAttachmentRepository.findById(uploadResponse.getId());
    assertTrue(attachment.isPresent());
    assertEquals(specialFileName, attachment.get().getFileName());
  }

  @Test
  @Sql("/db/tms/tms-test-plan/tms-test-plan-fill.sql")
  void deleteTmsAttachment_ShouldReturnBadRequestAndKeepRow_WhenLinkedAndLinksCascade()
      throws Exception {
    // Given the link foreign keys of migration 232 (ON DELETE CASCADE), which the test schema
    // does not have yet; DDL is transactional and rolled back with the test
    for (var table : List.of("tms_text_manual_scenario_attachment", "tms_step_attachment",
        "tms_manual_scenario_preconditions_attachment",
        "tms_test_case_execution_comment_attachment")) {
      entityManager.createNativeQuery("ALTER TABLE " + table
          + " DROP CONSTRAINT " + table + "_fk_attachment, ADD CONSTRAINT " + table
          + "_fk_attachment FOREIGN KEY (attachment_id) REFERENCES tms_attachment (id)"
          + " ON DELETE CASCADE").executeUpdate();
    }
    // and an attachment linked to a text manual scenario
    entityManager.createNativeQuery(
        "INSERT INTO tms_attachment (id, file_name, file_size, path_to_file, project_id) "
            + "VALUES (9003, 'linked', 1, 'p/9003', 1)").executeUpdate();
    entityManager.createNativeQuery(
        "INSERT INTO tms_text_manual_scenario_attachment (text_manual_scenario_id, attachment_id) "
            + "VALUES (104, 9003)").executeUpdate();

    // When deleting it, then it is refused as in use
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/9003")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(
            containsString("Attachment 9003 is in use and cannot be deleted")));

    // and the attachment and its link are kept
    entityManager.clear();
    assertTrue(tmsAttachmentRepository.findById(9003L).isPresent());
    assertTrue(tmsAttachmentRepository.isAttachmentInUse(9003L));
  }

  @Test
  @Sql("/db/tms/tms-test-plan/tms-test-plan-fill.sql")
  void isAttachmentInUse_ReturnsFalse_WhenAttachmentHasNoLinks() {
    entityManager.createNativeQuery(
        "INSERT INTO tms_attachment (id, file_name, file_size, path_to_file, project_id) "
            + "VALUES (9004, 'unlinked', 1, 'p/9004', 1)").executeUpdate();

    assertFalse(tmsAttachmentRepository.isAttachmentInUse(9004L));
  }

  // Helper method to upload test attachments
  private UploadAttachmentRS uploadTestAttachment(String fileName, String contentType)
      throws Exception {
    var file = new MockMultipartFile(
        "file",
        fileName,
        contentType,
        ("test content for " + fileName).getBytes()
    );

    var result = mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/attachment/upload")
                .file(file)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    return mapper.readValue(result.getResponse().getContentAsString(), UploadAttachmentRS.class);
  }

  @Test
  @Sql("/db/tms/tms-test-plan/tms-test-plan-fill.sql")
  void setExpirationForUnusedAttachments_SetsTtlOnlyOnUnreferencedAttachments() {
    entityManager.createNativeQuery(
        "INSERT INTO tms_attachment (id, file_name, file_size, path_to_file, project_id) "
            + "VALUES (9001, 'unused', 1, 'p/9001', 1), (9002, 'used', 1, 'p/9002', 1)")
        .executeUpdate();
    entityManager.createNativeQuery(
        "INSERT INTO tms_text_manual_scenario_attachment (text_manual_scenario_id, attachment_id) "
            + "VALUES (104, 9002)").executeUpdate();
    var expiration = Instant.parse("2000-01-01T00:00:00Z");

    tmsAttachmentRepository.setExpirationForUnusedAttachments(expiration);
    entityManager.clear();

    assertEquals(expiration, tmsAttachmentRepository.findById(9001L).orElseThrow().getExpiresAt());
    assertEquals(null, tmsAttachmentRepository.findById(9002L).orElseThrow().getExpiresAt());

    // 9001 is expired now and gets deleted; 9002 has no TTL and is kept
    assertEquals(1, tmsAttachmentRepository.deleteIfExpired(9001L, Instant.now()));
    assertEquals(0, tmsAttachmentRepository.deleteIfExpired(9002L, Instant.now()));
  }
}
