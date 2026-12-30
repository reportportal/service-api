package com.epam.reportportal.base.core.tms.controller.integration;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.in;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.api.model.FilterOperation;
import com.epam.reportportal.api.model.SearchCriteriaRQ;
import com.epam.reportportal.api.model.SearchCriteriaSearchCriteriaInner;
import com.epam.reportportal.base.core.tms.dto.DeleteTagsRQ;
import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioAttachmentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioPreconditionsRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioType;
import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.dto.TmsStepRQ;
import com.epam.reportportal.base.core.tms.dto.TmsStepsManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseAttributeRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchReorderTestCasesRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsAttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsManualScenarioAttributeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsManualScenarioRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsStepRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsStepsManualScenarioRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseAttributeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseVersionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestFolderRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTextManualScenarioRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseVersion;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlMergeMode;
import org.springframework.test.context.jdbc.SqlMergeMode.MergeMode;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Integration tests for TestCaseController
 */
@Sql("/db/tms/tms-test-case/tms-test-case-fill.sql")
@ExtendWith(MockitoExtension.class)
public class TmsTestCaseIntegrationTest extends BaseMvcTest {

  private static final String UUID_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

  private static final String SUPERADMIN_PROJECT_KEY = "superadmin_personal";
  private static final String FOLDER_VALIDATION_MESSAGE =
      "Either testFolderId or testFolderName must be provided and not empty";
  private static final String DEFAULT_PROJECT_KEY = "default_personal";

  @Autowired
  private TmsTestCaseRepository testCaseRepository;

  @Autowired
  private TmsTestFolderRepository tmsTestFolderRepository;

  @Autowired
  private TmsTestCaseVersionRepository testCaseVersionRepository;

  @Autowired
  private TmsTestCaseVersionRepository tmsTestCaseVersionRepository;

  @Autowired
  private TmsManualScenarioRepository manualScenarioRepository;

  @Autowired
  private TmsTextManualScenarioRepository textManualScenarioRepository;

  @Autowired
  private TmsStepsManualScenarioRepository stepsManualScenarioRepository;

  @Autowired
  private TmsStepRepository stepRepository;

  @Autowired
  private TmsTestCaseAttributeRepository testCaseAttributeRepository;

  @Autowired
  private TmsManualScenarioAttributeRepository manualScenarioAttributeRepository;

  @Autowired
  private TmsAttachmentRepository tmsAttachmentRepository;

  @PersistenceContext
  private EntityManager entityManager;

  private final JsonMapper mapper = JsonMapper.builder()
      .addModule(new JsonNullableJackson3Module())
      .build();

  @Test
  void createTestCaseWithoutManualScenarioIntegrationTest() throws Exception {
    // Given
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(3L);

    var testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case Without Manual Scenario");
    testCaseRQ.setDescription("Description for test case without manual scenario");
    testCaseRQ.setTestFolderId(3L);
    testCaseRQ.setAttributes(List.of(attribute));
    testCaseRQ.setPriority("MEDIUM");
    // No manualScenario specified

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case Without Manual Scenario"))
        .andExpect(
            jsonPath("$.description").value("Description for test case without manual scenario"))
        .andExpect(jsonPath("$.priority").value("MEDIUM"))
        .andExpect(jsonPath("$.manualScenario").doesNotExist()); // No manual scenario in response

    // Then - Verify test case is created with default version but without manual scenario
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case Without Manual Scenario"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertEquals(3L, createdTestCase.get().getTestFolder().getId());
    assertEquals("MEDIUM", createdTestCase.get().getPriority());

    // Verify default version is created
    assertFalse(createdTestCase.get().getVersions().isEmpty());

    var defaultVersion = createdTestCase.get().getVersions().stream()
        .filter(TmsTestCaseVersion::isDefault)
        .findFirst();

    assertTrue(defaultVersion.isPresent());

    // Verify no manual scenario is attached to the default version
    assertNull(defaultVersion.get().getManualScenario());

    // Verify test case has the correct attributes
    var testCaseTags = testCaseAttributeRepository.findAllById_TestCaseId(
        createdTestCase.get().getId());
    assertFalse(testCaseTags.isEmpty());
  }

  @Test
  void createTestCaseWithExistingFolderIdIntegrationTest() throws Exception {
    // Given
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(3L);

    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case with Existing Folder ID");
    testCaseRQ.setDescription("Description for test case with existing folder ID");
    testCaseRQ.setTestFolderId(3L); // Use existing folder by ID
    testCaseRQ.setAttributes(List.of(attribute));

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case with Existing Folder ID"));

    // Then - Verify test case is created with correct folder
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case with Existing Folder ID"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertEquals(3L, createdTestCase.get().getTestFolder().getId());
  }

  @Test
  void createTestCaseWithNonExistentFolderIdIntegrationTest() throws Exception {
    // Given
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case with Invalid Folder");
    testCaseRQ.setDescription("Description for test case with invalid folder");
    testCaseRQ.setTestFolderId(999L); // Non-existent folder ID

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When/Then - should return error for non-existent folder
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void createTestCaseWithNewRootFolderIntegrationTest() throws Exception {
    // Given - test case with folder name instead of ID (should create new folder)
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case with New Folder");
    testCaseRQ.setDescription("Description for test case with new folder");
    testCaseRQ.setTestFolder(NewTestFolderRQ.builder().name("New Test Folder").build());

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case with New Folder"));

    entityManager.clear();

    // Then - Verify new folder was created and assigned to test case
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case with New Folder"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertNotNull(createdTestCase.get().getTestFolder());

    var testFolder = tmsTestFolderRepository.findById(
        createdTestCase.get().getTestFolder().getId());

    assertTrue(testFolder.isPresent());
    assertEquals("New Test Folder", testFolder.get().getName());
  }

  @Test
  void createTestCaseWithNewNestedFolderIntegrationTest() throws Exception {
    // Given - test case with new folder that has a parent
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case with Nested Folder");
    testCaseRQ.setDescription("Description for test case with nested folder");
    testCaseRQ.setTestFolder(NewTestFolderRQ.builder()
        .name("New Nested Folder")
        .parentTestFolderId(3L) // Parent folder ID
        .build());

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case with Nested Folder"));

    entityManager.clear();

    // Then - Verify new nested folder was created
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case with Nested Folder"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertNotNull(createdTestCase.get().getTestFolder());

    var testFolder = tmsTestFolderRepository.findById(
        createdTestCase.get().getTestFolder().getId());

    assertTrue(testFolder.isPresent());
    assertEquals("New Nested Folder", testFolder.get().getName());
    assertEquals(3L, testFolder.get().getParentTestFolder().getId());
  }

  @Test
  void createTestCaseWithoutFolderValidationIntegrationTest() throws Exception {
    // Given - test case without any folder information
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case without Folder");
    testCaseRQ.setDescription("Description for test case without folder");
    // No testFolderId or testFolder specified

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When/Then - should return validation error
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(4001))
        .andExpect(content().string(containsString(FOLDER_VALIDATION_MESSAGE)));
  }

  @Test
  void createTestCaseWithBothFolderOptionsValidationIntegrationTest() throws Exception {
    // Given - test case with both testFolderId and testFolder (should be validation error)
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Test Case with Both Folder Options");
    testCaseRQ.setDescription("Description for test case with both folder options");
    testCaseRQ.setTestFolderId(3L);
    testCaseRQ.setTestFolder(NewTestFolderRQ.builder().name("New Folder").build());

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When/Then - should return validation error
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(4001))
        .andExpect(content().string(containsString(FOLDER_VALIDATION_MESSAGE)));
  }

  @Test
  void createTextTestCaseWithManualScenarioIntegrationTest() throws Exception {
    // Given
    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Text Scenario")
        .description("Description for test case with text scenario")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Text Scenario"))
        .andExpect(jsonPath("$.manualScenario").exists())
        .andExpect(jsonPath("$.manualScenario.manualScenarioType").value("TEXT"));

    // Then - Verify database state
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case With Text Scenario"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertEquals(3L, createdTestCase.get().getTestFolder().getId());

    if (!createdTestCase.get().getVersions().isEmpty()) {
      var defaultVersion = createdTestCase.get().getVersions().stream()
          .filter(TmsTestCaseVersion::isDefault)
          .findFirst();

      assertTrue(defaultVersion.isPresent());
      assertNotNull(defaultVersion.get().getManualScenario());

      // Verify text scenario is created
      var manualScenario = defaultVersion.get().getManualScenario();
      assertNotNull(manualScenario.getTextScenario());
      assertEquals("Expected result", manualScenario.getTextScenario().getExpectedResult());
    }
  }

  @Test
  void createStepsTestCaseWithManualScenarioIntegrationTest() throws Exception {
    // Given
    var firstStep = TmsStepRQ.builder()
        .instructions("Instructions 1")
        .expectedResult("Expected result 1")
        .build();
    var secondStep = TmsStepRQ.builder()
        .instructions("Instructions 2")
        .expectedResult("Expected result 2")
        .build();
    var manualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .steps(List.of(firstStep, secondStep))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Steps Scenario")
        .description("Description for test case with steps scenario")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Steps Scenario"))
        .andExpect(jsonPath("$.manualScenario").exists())
        .andExpect(jsonPath("$.manualScenario.manualScenarioType").value("STEPS"));

    // Then - Verify database state
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case With Steps Scenario"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertEquals(3L, createdTestCase.get().getTestFolder().getId());

    if (!createdTestCase.get().getVersions().isEmpty()) {
      var defaultVersion = createdTestCase.get().getVersions().stream()
          .filter(TmsTestCaseVersion::isDefault)
          .findFirst();

      assertTrue(defaultVersion.isPresent());
      assertNotNull(defaultVersion.get().getManualScenario());

      var manualScenario = defaultVersion.get().getManualScenario();

      // Verify steps scenario is created
      assertNotNull(manualScenario.getStepsScenario());
      assertThat(manualScenario.getStepsScenario().getSteps())
          .isNotNull()
          .isNotEmpty()
          .hasSize(2);
    }
  }

  @Test
  void createStepsTestCaseWithManualScenarioInProjectDefaultIntegrationTest() throws Exception {
    // Given
    var firstStep = TmsStepRQ.builder()
        .instructions("Instructions 1")
        .expectedResult("Expected result 1")
        .build();
    var secondStep = TmsStepRQ.builder()
        .instructions("Instructions 2")
        .expectedResult("Expected result 2")
        .build();
    var manualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .steps(List.of(firstStep, secondStep))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Steps Scenario for default project")
        .description("Description for test case with steps scenario for default project")
        .testFolderId(9L)
        .manualScenario(manualScenarioRQ)
        .build();

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + DEFAULT_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Steps Scenario for default project"));

    // Then - Verify database state
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case With Steps Scenario for default project"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertNotNull(createdTestCase.get().getTestFolder());
    assertEquals(9L, createdTestCase.get().getTestFolder().getId());

    var testFolder = createdTestCase.get().getTestFolder();
    assertEquals(2, testFolder.getProject().getId());

    if (!createdTestCase.get().getVersions().isEmpty()) {
      var defaultVersion = createdTestCase.get().getVersions().stream()
          .filter(TmsTestCaseVersion::isDefault)
          .findFirst();

      assertTrue(defaultVersion.isPresent());
      assertNotNull(defaultVersion.get().getManualScenario());

      var manualScenario = defaultVersion.get().getManualScenario();

      // Verify steps scenario is created
      assertNotNull(manualScenario.getStepsScenario());
      assertThat(manualScenario.getStepsScenario().getSteps())
          .isNotNull()
          .isNotEmpty()
          .hasSize(2);
    }
  }

  @Test
  void createStepsTestCaseWithManualScenarioWithoutStepsIntegrationTest() throws Exception {
    // Given
    var manualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Steps Scenario without steps")
        .description("Description for test case with steps scenario")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .priority("HIGH")
        .build();

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Steps Scenario without steps"));

    // Then - Verify database state
    var createdTestCase = testCaseRepository.findAll().stream()
        .filter(tc -> tc.getName().equals("Test Case With Steps Scenario without steps"))
        .findFirst();

    assertTrue(createdTestCase.isPresent());
    assertEquals(3L, createdTestCase.get().getTestFolder().getId());

    if (!createdTestCase.get().getVersions().isEmpty()) {
      var defaultVersion = createdTestCase.get().getVersions().stream()
          .filter(TmsTestCaseVersion::isDefault)
          .findFirst();

      assertTrue(defaultVersion.isPresent());
      assertNotNull(defaultVersion.get().getManualScenario());

      var manualScenario = defaultVersion.get().getManualScenario();

      // Verify steps scenario is created but without steps
      assertNotNull(manualScenario.getStepsScenario());
      assertThat(manualScenario.getStepsScenario().getSteps()).isNullOrEmpty();
    }
  }

  @Test
  void getTestCaseByIdIntegrationTest() throws Exception {
    // Given
    Optional<TmsTestCase> testCase = testCaseRepository.findById(4L);

    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/4")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(testCase.get().getId()))
        .andExpect(jsonPath("$.name").value(testCase.get().getName()))
        .andExpect(jsonPath("$.description").value(testCase.get().getDescription()));
  }

  @Test
  void getTestCasesBySearchCriteriaIntegrationTest() throws Exception {
    // When/Then - Search by name
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("search", "Search")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray());
  }

  @Test
  void getTestCasesByFolderIdCriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by folder
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", "7")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(7)); // 7 test cases in folder 7
  }

  @Test
  void getTestCasesByFolderIdFullTestSearchIntegrationTest() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", "8")
            .param("filter.fts.search", "Test for full-text search")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(2)); // 2 such test cases in folder 8

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", "8")
            .param("filter.fts.search", "LOW")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(
            3)); // 3 test cases in folder 8 with priority == LOW

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", "8")
            .param("filter.fts.search", "3test")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(
            jsonPath("$.content.length()").value(
                1)); // 1 test cases with name == '3test' in folder 8
  }

  @Test
  void getTestCasesByMultipleCriteriaIntegrationTest() throws Exception {
    // When/Then - Search by name and filter by folder
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("search", "Login")
            .param("testFolderId", "7")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray());
  }

  @Test
  void updateTestCaseWithExistingFolderIdIntegrationTest() throws Exception {
    // Given
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(4L);

    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Updated Test Case 5");
    testCaseRQ.setDescription("Updated description for test case 5");
    testCaseRQ.setTestFolderId(5L); // Use existing folder ID
    testCaseRQ.setAttributes(List.of(attribute));

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/5")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    Optional<TmsTestCase> testCase = testCaseRepository.findById(5L);

    assertTrue(testCase.isPresent());
    assertEquals(testCaseRQ.getName(), testCase.get().getName());
    assertEquals(testCaseRQ.getDescription(), testCase.get().getDescription());
    assertEquals(testCaseRQ.getTestFolderId(), testCase.get().getTestFolder().getId());
  }

  @Test
  void updateTestCaseKeepsSourceUpdatedAtOfTheSync() throws Exception {
    var sourceUpdatedAt = Instant.parse("2026-01-15T10:00:00Z");
    var testCase = testCaseRepository.findById(5L).orElseThrow();
    testCase.setSourceUpdatedAt(sourceUpdatedAt);
    testCaseRepository.saveAndFlush(testCase);

    var request = new TmsTestCaseRQ();
    request.setName("Updated by PUT");
    request.setTestFolderId(5L);
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/5")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated by PUT"));

    entityManager.flush();
    entityManager.clear();
    assertEquals(sourceUpdatedAt,
        testCaseRepository.findById(5L).orElseThrow().getSourceUpdatedAt());
  }

  @Test
  void updateTestCaseWithNewFolderIntegrationTest() throws Exception {
    // Give

    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Updated Test Case 5 with New Folder");
    testCaseRQ.setDescription("Updated description for test case 5 with new folder");
    testCaseRQ.setTestFolder(NewTestFolderRQ.builder()
        .name("Updated New Folder")
        .build()); // Create new folder

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/5")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(5L))
        .andExpect(jsonPath("$.name").value(testCaseRQ.getName()))
        .andExpect(jsonPath("$.description").value(testCaseRQ.getDescription()));
  }

  @Test
  void updateTestCaseWithNonExistentFolderIntegrationTest() throws Exception {
    // Given
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Updated Test Case with Invalid Folder");
    testCaseRQ.setDescription("Updated description");
    testCaseRQ.setTestFolderId(999L); // Non-existent folder ID

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When/Then - should return error for non-existent folder
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/5")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void updateTextTestCaseWithManualScenarioIntegrationTest() throws Exception {
    // Given
    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .executionEstimationTime(JsonNullable.of(123))
        .requirements(List.of(TmsRequirementRQ.builder()
            .id("REQ-001")
            .value("http://requirements.com")
            .build()))
        .instructions("Updated instructions")
        .expectedResult("Updated expected result")
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Updated Test Case 17")
        .description("Updated description for test case 17")
        .testFolderId(7L)
        .manualScenario(manualScenarioRQ)
        .build();

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/17")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Test Case 17"));

    // Then
    Optional<TmsTestCase> testCase = testCaseRepository.findById(17L);
    assertTrue(testCase.isPresent());
    assertEquals("Updated Test Case 17", testCase.get().getName());
    assertEquals(7L, testCase.get().getTestFolder().getId());
  }

  @Test
  void patchTestCaseWithExplicitNullClearsExecutionEstimationTime() throws Exception {
    var scenario = manualScenarioRepository.findById(3L).orElseThrow();
    assertEquals(20, scenario.getExecutionEstimationTime());

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/6")
            .contentType(APPLICATION_JSON)
            .content("""
                {"manualScenario":{"manualScenarioType":"TEXT","executionEstimationTime":null}}
                """)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.flush();
    entityManager.clear();
    assertNull(manualScenarioRepository.findById(3L).orElseThrow().getExecutionEstimationTime());
  }

  @Test
  void patchTestCaseWithExistingFolderIdIntegrationTest() throws Exception {
    // Given
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(6L);
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Patched Test Case 6");
    testCaseRQ.setDescription("Patched description for test case 6");
    testCaseRQ.setTestFolderId(6L);
    testCaseRQ.setAttributes(List.of(attribute));

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/6")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    Optional<TmsTestCase> testCase = testCaseRepository.findById(6L);

    assertTrue(testCase.isPresent());
    assertEquals(testCaseRQ.getName(), testCase.get().getName());
    assertEquals(testCaseRQ.getDescription(), testCase.get().getDescription());
    assertEquals(testCaseRQ.getTestFolderId(), testCase.get().getTestFolder().getId());
    // Priority must stay unchanged when it is omitted from the PATCH request
    // (regression test for the "move resets priority to UNSPECIFIED" bug)
    assertEquals("LOW", testCase.get().getPriority());
  }

  @Test
  void patchTestCaseWithoutPriorityShouldNotResetExistingPriorityIntegrationTest()
      throws Exception {
    // Given - test case 6 has priority LOW
    Optional<TmsTestCase> before = testCaseRepository.findById(6L);
    assertTrue(before.isPresent());
    assertEquals("LOW", before.get().getPriority());

    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setTestFolderId(6L);
    // priority is intentionally omitted, simulating e.g. a Move / drag-and-drop
    // PATCH, or any other partial update that does not send priority

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/6")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then - priority must remain untouched
    Optional<TmsTestCase> testCase = testCaseRepository.findById(6L);
    assertTrue(testCase.isPresent());
    assertEquals("LOW", testCase.get().getPriority());
  }

  @Test
  void patchTestCaseWithNewFolderIntegrationTest() throws Exception {
    // Given
    var attribute = new TmsTestCaseAttributeRQ();
    attribute.setId(6L);
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Patched Test Case 6 with New Folder");
    testCaseRQ.setDescription("Patched description for test case 6 with new folder");
    testCaseRQ.setTestFolder(NewTestFolderRQ.builder()
        .name("Patched New Folder")
        .build());
    testCaseRQ.setAttributes(List.of(attribute));

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/6")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(6L))
        .andExpect(jsonPath("$.name").value(testCaseRQ.getName()))
        .andExpect(jsonPath("$.description").value(testCaseRQ.getDescription()));

    entityManager.flush();

    // Then
    Optional<TmsTestCase> testCase = testCaseRepository.findById(6L);

    assertTrue(testCase.isPresent());

    var testFolder = tmsTestFolderRepository.findById(testCase.get().getTestFolder().getId());

    assertTrue(testFolder.isPresent());
    assertEquals("Patched New Folder", testFolder.get().getName());
    // Priority must stay unchanged when it is omitted from the PATCH request
    assertEquals("LOW", testCase.get().getPriority());
  }

  @Test
  void patchTestCaseWithNonExistentFolderIntegrationTest() throws Exception {
    // Given
    TmsTestCaseRQ testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Patched Test Case with Invalid Folder");
    testCaseRQ.setTestFolderId(999L); // Non-existent folder ID

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When/Then - should return error for non-existent folder
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/6")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void deleteTestCaseWithAllRelatedEntitiesIntegrationTest() throws Exception {
    // Given - Test case 34 has versions, manual scenarios, and steps
    var testCaseId = 34L;

    // When
    mockMvc
        .perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());

    // Then - Verify all related entities are deleted
    assertTrue(testCaseRepository.findById(testCaseId).isEmpty());
    assertTrue(testCaseVersionRepository.findAll().stream()
        .filter(v -> v.getTestCase().getId().equals(testCaseId)).toList().isEmpty());
    assertTrue(manualScenarioRepository.findAll().stream()
        .filter(ms -> ms.getTestCaseVersion().getTestCase().getId().equals(testCaseId)).toList()
        .isEmpty());
    assertTrue(textManualScenarioRepository.findAll().stream()
        .filter(tms -> tms.getManualScenario().getTestCaseVersion().getTestCase().getId()
            .equals(testCaseId)).toList().isEmpty());
    assertTrue(stepsManualScenarioRepository.findAll().stream()
        .filter(sms -> sms.getManualScenario().getTestCaseVersion().getTestCase().getId()
            .equals(testCaseId)).toList().isEmpty());
    assertTrue(stepRepository.findAll().stream()
        .filter(
            s -> s.getStepsManualScenario().getManualScenario().getTestCaseVersion().getTestCase()
                .getId()
                .equals(testCaseId)).toList().isEmpty());
  }

  @Test
  void deleteTestCaseWithAttributesIntegrationTest() throws Exception {
    // Given - Test case 13 has an attribute
    var testCaseId = 13L;
    assertFalse(testCaseAttributeRepository.findAllById_TestCaseId(testCaseId).isEmpty());

    // When
    mockMvc
        .perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());
    // The request runs in the test transaction: flush to write what a commit would write
    entityManager.flush();
    entityManager.clear();

    // Then
    assertTrue(testCaseRepository.findById(testCaseId).isEmpty());
    assertTrue(testCaseAttributeRepository.findAllById_TestCaseId(testCaseId).isEmpty());
  }

  @Test
  void deleteTestCasesIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(7L, 8L);
    BatchDeleteTestCasesRQ deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());

    // Then
    assertTrue(testCaseRepository.findById(7L).isEmpty());
    assertTrue(testCaseRepository.findById(8L).isEmpty());
  }

  @Test
  void batchPatchTestCasesIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(9L, 10L);
    Long newFolderId = 6L;

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(newFolderId)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    Optional<TmsTestCase> testCase9After = testCaseRepository.findById(9L);
    Optional<TmsTestCase> testCase10After = testCaseRepository.findById(10L);

    assertTrue(testCase9After.isPresent());
    assertTrue(testCase10After.isPresent());
    assertEquals(newFolderId, testCase9After.get().getTestFolder().getId());
    assertEquals(newFolderId, testCase10After.get().getTestFolder().getId());
  }

  @Test
  void batchPatchTestCasesWithPriorityIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(13L, 14L);
    String newPriority = "high";

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .priority(newPriority)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    Optional<TmsTestCase> testCase13After = testCaseRepository.findById(13L);
    Optional<TmsTestCase> testCase14After = testCaseRepository.findById(14L);

    assertTrue(testCase13After.isPresent());
    assertTrue(testCase14After.isPresent());
    assertEquals("HIGH", testCase13After.get().getPriority());
    assertEquals("HIGH", testCase14After.get().getPriority());
  }

  @Test
  void batchPatchTestCasesWithAllFieldsIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(30L, 31L);
    Long newFolderId = 5L;
    String newPriority = "HIGH";

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(newFolderId)
        .priority(newPriority)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then
    Optional<TmsTestCase> testCase30After = testCaseRepository.findById(30L);
    Optional<TmsTestCase> testCase31After = testCaseRepository.findById(31L);

    assertTrue(testCase30After.isPresent());
    assertTrue(testCase31After.isPresent());

    // Check folder update
    assertEquals(newFolderId, testCase30After.get().getTestFolder().getId());
    assertEquals(newFolderId, testCase31After.get().getTestFolder().getId());

    // Check priority update
    assertEquals(newPriority, testCase30After.get().getPriority());
    assertEquals(newPriority, testCase31After.get().getPriority());
  }

  @Test
  void batchPatchTestCasesWithAllNullFieldsIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(26L, 27L);

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(null)
        .priority(null)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void batchPatchTestCasesWithNonExistentFolderIdIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(32L, 33L);
    Long nonExistentFolderId = 999L;

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(nonExistentFolderId)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When/Then - should return error for non-existent folder
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(
            containsString("'Test Folder with id: 999 for project: 1' not found")));
  }

  @Test
  void batchPatchTestCasesWithNewFolderIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(38L, 39L);
    var newFolder = NewTestFolderRQ.builder()
        .name("New Batch Patch Folder")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then - Verify new folder was created and test cases were moved
    Optional<TmsTestCase> testCase38After = testCaseRepository.findById(38L);
    Optional<TmsTestCase> testCase39After = testCaseRepository.findById(39L);

    assertTrue(testCase38After.isPresent());
    assertTrue(testCase39After.isPresent());

    // Both test cases should be in the same new folder
    assertEquals(testCase38After.get().getTestFolder().getId(),
        testCase39After.get().getTestFolder().getId());

    // Verify the new folder was created with correct name
    var newFolderId = testCase38After.get().getTestFolder().getId();
    var createdFolder = tmsTestFolderRepository.findById(newFolderId);
    assertTrue(createdFolder.isPresent());
    assertEquals("New Batch Patch Folder", createdFolder.get().getName());
    assertNull(createdFolder.get().getParentTestFolder()); // Root folder
  }

  @Test
  void batchPatchTestCasesWithNewNestedFolderIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(40L, 41L);
    Long parentFolderId = 10L;
    var newFolder = NewTestFolderRQ.builder()
        .name("New Nested Batch Folder")
        .parentTestFolderId(parentFolderId)
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then - Verify new nested folder was created and test cases were moved
    Optional<TmsTestCase> testCase40After = testCaseRepository.findById(40L);
    Optional<TmsTestCase> testCase41After = testCaseRepository.findById(41L);

    assertTrue(testCase40After.isPresent());
    assertTrue(testCase41After.isPresent());

    // Both test cases should be in the same new folder
    assertEquals(testCase40After.get().getTestFolder().getId(),
        testCase41After.get().getTestFolder().getId());

    // Verify the new folder was created with correct name and parent
    var newFolderId = testCase40After.get().getTestFolder().getId();
    var createdFolder = tmsTestFolderRepository.findById(newFolderId);
    assertTrue(createdFolder.isPresent());
    assertEquals("New Nested Batch Folder", createdFolder.get().getName());
    assertNotNull(createdFolder.get().getParentTestFolder());
    assertEquals(parentFolderId, createdFolder.get().getParentTestFolder().getId());
  }

  @Test
  void batchPatchTestCasesWithNewFolderAndPriorityIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(42L, 43L);
    String newPriority = "CRITICAL";
    var newFolder = NewTestFolderRQ.builder()
        .name("New Folder With Priority Update")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .priority(newPriority)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then - Verify both folder and priority were updated
    Optional<TmsTestCase> testCase42After = testCaseRepository.findById(42L);
    Optional<TmsTestCase> testCase43After = testCaseRepository.findById(43L);

    assertTrue(testCase42After.isPresent());
    assertTrue(testCase43After.isPresent());

    // Both test cases should be in the same new folder
    assertEquals(testCase42After.get().getTestFolder().getId(),
        testCase43After.get().getTestFolder().getId());

    // Verify priority was updated
    assertEquals(newPriority, testCase42After.get().getPriority());
    assertEquals(newPriority, testCase43After.get().getPriority());

    // Verify folder name
    var newFolderId = testCase42After.get().getTestFolder().getId();
    var createdFolder = tmsTestFolderRepository.findById(newFolderId);
    assertTrue(createdFolder.isPresent());
    assertEquals("New Folder With Priority Update", createdFolder.get().getName());
  }

  @Test
  void batchPatchTestCasesWithBothFolderIdAndNewFolderValidationIntegrationTest() throws Exception {
    // Given - both testFolderId and testFolder provided (should fail validation)
    List<Long> testCaseIds = List.of(44L, 45L);
    var newFolder = NewTestFolderRQ.builder()
        .name("Conflicting New Folder")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(6L)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When/Then - should return validation error
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(
            content().string(containsString("Either testFolderId or testFolderName must be provided and not empty")));
  }

  @Test
  void batchPatchTestCasesWithNewFolderNonExistentParentIntegrationTest() throws Exception {
    // Given - new folder with non-existent parent
    List<Long> testCaseIds = List.of(46L, 47L);
    var newFolder = NewTestFolderRQ.builder()
        .name("Orphan Folder")
        .parentTestFolderId(999L) // Non-existent parent
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When/Then - should return not found for non-existent parent folder
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void batchPatchTestCasesWithNewFolderEmptyNameValidationIntegrationTest() throws Exception {
    // Given - new folder with empty name
    List<Long> testCaseIds = List.of(48L, 49L);
    var newFolder = NewTestFolderRQ.builder()
        .name("")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When/Then - should return 200
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  void batchPatchTestCasesWithSingleTestCaseAndNewFolderIntegrationTest() throws Exception {
    // Given - single test case with new folder
    List<Long> testCaseIds = List.of(50L);
    var newFolder = NewTestFolderRQ.builder()
        .name("Single Test Case New Folder")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then
    Optional<TmsTestCase> testCase50After = testCaseRepository.findById(50L);
    assertTrue(testCase50After.isPresent());

    var newFolderId = testCase50After.get().getTestFolder().getId();
    var createdFolder = tmsTestFolderRepository.findById(newFolderId);
    assertTrue(createdFolder.isPresent());
    assertEquals("Single Test Case New Folder", createdFolder.get().getName());
  }

  @Test
  void batchPatchTestCasesWithNewFolderInDifferentProjectIntegrationTest() throws Exception {
    // Given - test cases from default project with new folder
    List<Long> testCaseIds = List.of(51L, 52L);
    var newFolder = NewTestFolderRQ.builder()
        .name("Default Project New Folder")
        .build();

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolder(newFolder)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + DEFAULT_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Then - Verify new folder was created in correct project
    Optional<TmsTestCase> testCase51After = testCaseRepository.findById(51L);
    assertTrue(testCase51After.isPresent());

    var newFolderId = testCase51After.get().getTestFolder().getId();
    var createdFolder = tmsTestFolderRepository.findById(newFolderId);
    assertTrue(createdFolder.isPresent());
    assertEquals("Default Project New Folder", createdFolder.get().getName());
    assertEquals(2L, createdFolder.get().getProject().getId()); // default_personal project id
  }


  @Test
  void importTestCasesFromCsvIntegrationTest() throws Exception {
    // Given
    var csvContent =
        "path,priority,summary,test steps,expected result,status,test type,description,labels,components,versions,bugs (not imported),requirements\n"
            + "APP/Settings/Update user preferences,High,CSV Test Case 1,\"# Open 'Preferences' tab\n#* 'Theme' dropdown\n#* 'Language' dropdown\n#* 'Notifications' toggle\n#* 'Privacy' settings section\n# Save changes\",\"# 'Theme' dropdown shows available themes\n# 'Language' dropdown lists supported languages\n# 'Notifications' toggle is present and can be switched\n# 'Privacy' section is visible\n# Changes are saved and confirmation message appears\",Untested,Manual,,SmokeTest;v1.0,User management,,,REQ-1001\n"
            + "APP/Settings/Update user preferences,Medium,CSV Test Case 2,\"# Click on 'Language' dropdown\n# Select 'Spanish'\n# Save changes\n# Refresh the page\",\"# 'Language' dropdown expands\n# 'Spanish' is selected\n# Confirmation message appears\n# Interface language changes to Spanish after refresh\",Untested,Manual,,Regression;v1.0,User management,,,REQ-1002";

    MockMultipartFile file = new MockMultipartFile(
        "file",
        "testcases.csv",
        "text/csv",
        csvContent.getBytes()
    );

    // When
    mockMvc.perform(multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/import")
            .file(file)
            .param("testFolderId", String.valueOf(4L))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    var testCase1 = testCaseRepository.findAll().stream()
        .filter(tc -> "CSV Test Case 1".equals(tc.getName()))
        .findFirst();
    var testCase2 = testCaseRepository.findAll().stream()
        .filter(tc -> "CSV Test Case 2".equals(tc.getName()))
        .findFirst();

    assertTrue(testCase1.isPresent());
    assertEquals("HIGH", testCase1.get().getPriority());

    assertTrue(testCase2.isPresent());
    assertEquals("MEDIUM", testCase2.get().getPriority());
  }

  @Test
  void importTestCasesWithUnsupportedFormatIntegrationTest() throws Exception {
    // Given
    MockMultipartFile file = new MockMultipartFile(
        "file",
        "testcases.xml",
        "application/xml",
        "<testcases></testcases>".getBytes()
    );

    // When/Then - should return error for unsupported format
    mockMvc.perform(
            multipart("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/import")
                .file(file)
                .param("testFolderId", String.valueOf(3L))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(
            content().string(containsString(
                "Unsupported import format: xml"
            ))
        );
  }

  @Test
  void exportTestCasesToJsonIntegrationTest() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/export")
            .param("ids", "4,5,6")
            .param("format", "JSON")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"test_cases_export.json\""));
  }

  @Test
  void exportTestCasesToCsvIntegrationTest() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/export")
            .param("ids", "4,5")
            .param("format", "CSV")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(content().contentType("text/csv;charset=UTF-8"))
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"test_cases_export.csv\""));
  }

  @Test
  void exportAllTestCasesIntegrationTest() throws Exception {
    // When/Then - Export all test cases (no ids parameter)
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/export")
            .param("format", "JSON")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"));
  }

  @Test
  void exportTestCasesWithAttachmentsIntegrationTest() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/export")
            .param("ids", "4,5")
            .param("format", "JSON")
            .param("includeAttachments", "true")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/json;charset=UTF-8"))
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"test_cases_export_with_attachments.json\""));
  }

  @Test
  void exportTestCasesWithInvalidFormatIntegrationTest() throws Exception {
    // When/Then - should return error for unsupported format
    mockMvc
        .perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/export")
            .param("format", "XML")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(
            content().string(containsString(
                "Unsupported export format: XML"
            ))
        );
  }

  @Test
  void deleteTagsFromTestCaseIntegrationTest() throws Exception {
    // Given - test case 4 has attribute 4 with value 'test value 4'
    var testCaseId = 4L;
    var tagIdsToDelete = List.of(4L);

    // Verify tag exists before deletion
    var tagsBefore = testCaseAttributeRepository.findAllById_TestCaseId(testCaseId);
    assertTrue(tagsBefore.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));

    var deleteRequest = DeleteTagsRQ.builder()
        .tagIds(tagIdsToDelete)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When
    mockMvc.perform(
            delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId + "/tags")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());

    // Then - Verify tag is deleted
    var tagsAfter = testCaseAttributeRepository.findAllById_TestCaseId(testCaseId);
    assertFalse(tagsAfter.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));
  }

  @Test
  void deleteTagsFromTestCaseWithMultipleTagsIntegrationTest() throws Exception {
    // Given - test case 9 has attribute 4, let's add another attribute for this test
    var testCaseId = 9L;

    // First verify existing tag
    var tagsBefore = testCaseAttributeRepository.findAllById_TestCaseId(testCaseId);
    assertTrue(tagsBefore.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));

    var tagIdsToDelete = List.of(4L); // Only delete attribute 4

    var deleteRequest = DeleteTagsRQ.builder()
        .tagIds(tagIdsToDelete)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When
    mockMvc.perform(
            delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId + "/tags")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());

    // Then - Verify specific tag is deleted
    var tagsAfter = testCaseAttributeRepository.findAllById_TestCaseId(testCaseId);
    assertFalse(tagsAfter.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));
  }

  @Test
  void deleteTagsFromTestCaseWithNonExistentTagsIntegrationTest() throws Exception {
    // Given - try to delete tags that don't exist on this test case
    var testCaseId = 4L;
    var nonExistentTagIds = List.of(999L, 888L);

    var deleteRequest = DeleteTagsRQ.builder()
        .tagIds(nonExistentTagIds)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When/Then - should succeed (no error for non-existent tags)
    mockMvc.perform(
            delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId + "/tags")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());
  }

  @Test
  void deleteTagsFromTestCaseWithEmptyTagListIntegrationTest() throws Exception {
    // Given
    var testCaseId = 5L;
    var emptyTagIds = Collections.<Long>emptyList();

    var deleteRequest = DeleteTagsRQ.builder()
        .tagIds(emptyTagIds)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When/Then - should return validation error
    mockMvc.perform(
            delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId + "/tags")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deleteTagsFromTestCaseWithNonExistentTestCaseIntegrationTest() throws Exception {
    // Given
    var nonExistentTestCaseId = 999L;
    var tagIds = List.of(1L, 2L);

    var deleteRequest = DeleteTagsRQ.builder()
        .tagIds(tagIds)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When/Then - should return not found
    mockMvc.perform(delete(
            "/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + nonExistentTestCaseId
                + "/tags")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void patchTestCaseAttributesAddAndRemoveIntegrationTest() throws Exception {
    // Given - prepare test cases with initial attributes
    var testCaseIds = List.of(4L, 5L);
    var attributeKeysToRemove = Set.of("test4"); // Remove attribute 4
    var attributeKeysToAdd = Set.of("test1", "test2"); // Add attributes 1 and 2

    // Verify initial state - test case 4 has attribute 4
    var tagsBeforeTestCase4 = testCaseAttributeRepository.findAllById_TestCaseId(4L);
    assertTrue(
        tagsBeforeTestCase4.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(attributeKeysToRemove)
        .attributeKeysToAdd(attributeKeysToAdd)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then - Verify attributes are added and removed correctly
    var tagsAfterTestCase4 = testCaseAttributeRepository.findAllById_TestCaseId(4L);
    var tagsAfterTestCase5 = testCaseAttributeRepository.findAllById_TestCaseId(5L);

    // Verify attribute 4 is removed from test case 4
    assertFalse(
        tagsAfterTestCase4.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));

    // Verify attributes 1 and 2 are added to both test cases
    assertTrue(
        tagsAfterTestCase4.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(1L)));
    assertTrue(
        tagsAfterTestCase4.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));
    assertTrue(
        tagsAfterTestCase5.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(1L)));
    assertTrue(
        tagsAfterTestCase5.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));
  }

  @Test
  void patchTestCaseAttributesOnlyAddIntegrationTest() throws Exception {
    // Given - only add attributes, no removal
    var testCaseIds = List.of(6L, 7L);
    var attributeKeysToAdd = Set.of("test3", "test4");

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToAdd(attributeKeysToAdd)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then - Verify attributes are added
    var tagsAfterTestCase6 = testCaseAttributeRepository.findAllById_TestCaseId(6L);
    var tagsAfterTestCase7 = testCaseAttributeRepository.findAllById_TestCaseId(7L);

    assertTrue(
        tagsAfterTestCase6.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(3L)));
    assertTrue(
        tagsAfterTestCase6.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));
    assertTrue(
        tagsAfterTestCase7.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(3L)));
    assertTrue(
        tagsAfterTestCase7.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));
  }

  @Test
  void patchTestCaseAttributesOnlyRemoveIntegrationTest() throws Exception {
    // Given - only remove attributes, no addition
    var testCaseIds = List.of(9L);
    var attributeKeysToRemove = Set.of("test4");

    // Verify initial state
    var tagsBeforeTestCase9 = testCaseAttributeRepository.findAllById_TestCaseId(9L);
    assertTrue(
        tagsBeforeTestCase9.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(attributeKeysToRemove)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then - Verify attribute is removed
    var tagsAfterTestCase9 = testCaseAttributeRepository.findAllById_TestCaseId(9L);
    assertFalse(
        tagsAfterTestCase9.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(4L)));
  }

  @Test
  void patchTestCaseAttributesWithOverlapIntegrationTest() throws Exception {
    // Given - same attribute in both add and remove lists (should be ignored)
    var testCaseIds = List.of(10L);
    var attributeKeysToRemove = Set.of("test1", "test2");
    var attributeKeysToAdd = Set.of("test1", "test3"); // 1L is in both lists

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(attributeKeysToRemove)
        .attributeKeysToAdd(attributeKeysToAdd)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then - Verify only attribute 2 is removed and attribute 3 is added
    // Attribute 1 should remain unchanged due to overlap
    var tagsAfterTestCase10 = testCaseAttributeRepository.findAllById_TestCaseId(10L);
    assertTrue(
        tagsAfterTestCase10.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(3L)));
    assertFalse(
        tagsAfterTestCase10.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));
  }

  @Test
  void patchTestCaseAttributesWithEmptyTestCaseIdsIntegrationTest() throws Exception {
    // Given
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(Collections.emptyList())
        .attributeKeysToAdd(Set.of("test1"))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should return validation error due to @NotEmpty
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void patchTestCaseAttributesWithNonExistentTestCasesIntegrationTest() throws Exception {
    // Given
    var nonExistentTestCaseIds = List.of(999L, 888L);
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(nonExistentTestCaseIds)
        .attributeKeysToAdd(Set.of("test1"))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should return not found error
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Cases with ids: [999, 888]")));
  }

  @Test
  void patchTestCaseAttributesWithMixedExistingAndNonExistentTestCasesIntegrationTest()
      throws Exception {
    // Given
    var mixedTestCaseIds = List.of(4L, 999L); // 4L exists, 999L doesn't
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(mixedTestCaseIds)
        .attributeKeysToAdd(Set.of("test1"))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should return not found error for non-existent test cases
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Cases with ids: [999]")));
  }

  @Test
  void patchTestCaseAttributesWithEmptyAttributeListsIntegrationTest() throws Exception {
    // Given - both lists are empty (should fail custom validation)
    var testCaseIds = List.of(11L);
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(Collections.emptySet())
        .attributeKeysToAdd(Collections.emptySet())
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should fail custom validation @ValidBatchPatchTestCaseAttributesRQ
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void patchTestCaseAttributesWithNullAttributeListsIntegrationTest() throws Exception {
    // Given - both lists are null (should fail custom validation)
    var testCaseIds = List.of(12L);
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(null)
        .attributeKeysToAdd(null)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should fail custom validation @ValidBatchPatchTestCaseAttributesRQ
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void patchTestCaseAttributesWithMalformedJsonIntegrationTest() throws Exception {
    // Given - malformed JSON
    String malformedJson = "{\"testCaseIds\": [4, 5], \"attributeKeysToAdd\": [\"test1\", \"test2\"";

    // When/Then - should return bad request
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(malformedJson)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void patchTestCaseAttributesWithNullTestCaseIdsIntegrationTest() throws Exception {
    // Given - null test case IDs
    String jsonContent = "{\"testCaseIds\": null, \"attributeKeysToAdd\": [\"test1\", \"test2\"]}";

    // When/Then - should return validation error due to @NotEmpty
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void patchTestCaseAttributesWithValidSingleAttributeListIntegrationTest() throws Exception {
    // Given - only one of the lists is populated (should pass custom validation)
    var testCaseIds = List.of(13L);
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(null)
        .attributeKeysToAdd(Set.of("test1", "test2"))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should succeed because at least one attribute list is not empty
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Verify attributes were added
    var tagsAfterTestCase13 = testCaseAttributeRepository.findAllById_TestCaseId(13L);
    assertTrue(
        tagsAfterTestCase13.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(1L)));
    assertTrue(
        tagsAfterTestCase13.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));
  }

  @Test
  void patchTestCaseAttributesWithValidRemoveOnlyIntegrationTest() throws Exception {
    // Given - only remove list is populated (should pass custom validation)
    var testCaseIds = List.of(37L);

    // Verify test case has attribute 2 before removal
    var tagsBeforeTestCase14 = testCaseAttributeRepository.findAllById_TestCaseId(37L);
    assertTrue(
        tagsBeforeTestCase14.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));

    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(Set.of("test2"))
        .attributeKeysToAdd(null)
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When/Then - should succeed because at least one attribute list is not empty
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    entityManager.clear();

    // Verify attribute was removed
    var tagsAfterTestCase14 = testCaseAttributeRepository.findAllById_TestCaseId(14L);
    assertFalse(
        tagsAfterTestCase14.stream().anyMatch(tag -> tag.getId().getAttributeId().equals(2L)));
  }

  @Test
  void patchTestCaseAttributes_ShouldCreateNonExistentAttributes() throws Exception {
    // Given
    var testCaseIds = List.of(4L);
    var newKey = "new_unique_key";
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToAdd(Set.of(newKey))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    var tagsAfter = testCaseAttributeRepository.findAllById_TestCaseId(4L);
    assertTrue(tagsAfter.stream().anyMatch(tag -> tag.getAttribute().getKey().equals(newKey)));
  }

  @Test
  void patchTestCaseAttributes_ShouldIgnoreNonExistentAttributesRemoval() throws Exception {
    // Given
    var testCaseIds = List.of(4L);
    var nonExistentKey = "non_existent_key";
    var patchRequest = BatchPatchTestCaseAttributesRQ.builder()
        .testCaseIds(testCaseIds)
        .attributeKeysToRemove(Set.of(nonExistentKey))
        .build();

    String jsonContent = mapper.writeValueAsString(patchRequest);

    // When
    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/attributes/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // No error expected
  }

  @Test
  void deleteTestCasesWithEmptyLocationIdsIntegrationTest() throws Exception {
    // Given
    BatchDeleteTestCasesRQ deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(Collections.emptyList())
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When/Then - should return bad request due to @NotEmpty validation
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deleteTestCasesWithNonExistentIdsIntegrationTest() throws Exception {
    // Given
    List<Long> nonExistentIds = List.of(999L, 1000L);
    BatchDeleteTestCasesRQ deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(nonExistentIds)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When/Then - should not throw exception, just silently ignore non-existent IDs
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void batchPatchTestCasesWithInvalidFolderIdIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(9L, 10L);
    Long nonExistentFolderId = 999L;

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(testCaseIds)
        .testFolderId(nonExistentFolderId)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    mockMvc.perform(
            patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(
            containsString("'Test Folder with id: 999 for project: 1' not found")));
  }

  @Test
  void batchPatchTestCasesWithNullFolderIdIntegrationTest() throws Exception {
    // Create request with null testFolderId - this should be handled by @NotNull validation
    String jsonContent = "{\"testCaseIds\": [9, 10], \"testFolderId\": null}";

    // When/Then - should fail validation due to @NotNull annotation
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void batchPatchTestCasesWithEmptyTestCaseIdsIntegrationTest() throws Exception {
    // Given
    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(Collections.emptyList())
        .testFolderId(9L)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When/Then - should return bad request due to @NotEmpty validation
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deleteTestCasesWithNullTestCaseIdsIntegrationTest() throws Exception {
    // Given - create request with null locationIds
    String jsonContent = "{\"testCaseIds\": null}";

    // When/Then - should return bad request due to @NotNull validation
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void batchPatchTestCasesWithNullTestCaseIdsIntegrationTest() throws Exception {
    // Given - create request with null locationIds
    String jsonContent = "{\"testCaseIds\": null, \"testFolderId\": 6}";

    // When/Then - should return bad request due to @NotNull validation
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deleteTestCasesWithSingleIdIntegrationTest() throws Exception {
    // Given
    List<Long> singleTestCaseId = List.of(11L);
    BatchDeleteTestCasesRQ deleteRequest = BatchDeleteTestCasesRQ.builder()
        .testCaseIds(singleTestCaseId)
        .build();

    String jsonContent = mapper.writeValueAsString(deleteRequest);

    // When
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNoContent());

    // Then
    assertTrue(testCaseRepository.findById(11L).isEmpty());
  }

  @Test
  void batchPatchTestCasesWithSingleIdIntegrationTest() throws Exception {
    // Given
    List<Long> singleTestCaseId = List.of(12L);
    Long newFolderId = 6L;

    BatchPatchTestCasesRQ batchPatchRequest = BatchPatchTestCasesRQ.builder()
        .testCaseIds(singleTestCaseId)
        .testFolderId(newFolderId)
        .build();

    String jsonContent = mapper.writeValueAsString(batchPatchRequest);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // Then
    Optional<TmsTestCase> testCaseAfter = testCaseRepository.findById(12L);
    assertTrue(testCaseAfter.isPresent());
    assertEquals(newFolderId, testCaseAfter.get().getTestFolder().getId());
  }

  @Test
  void deleteTestCasesWithMalformedJsonIntegrationTest() throws Exception {
    // Given - malformed JSON
    String malformedJson = "{\"locationIds\": [1, 2, 3";

    // When/Then - should return bad request due to malformed JSON
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(malformedJson)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void batchPatchTestCasesWithMalformedJsonIntegrationTest() throws Exception {
    // Given - malformed JSON
    String malformedJson = "{\"locationIds\": [1, 2], \"testFolderId\": 6";

    // When/Then - should return bad request due to malformed JSON
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType("application/json")
            .content(malformedJson)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void getTestCasesByTestPlanIdCriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "1")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(
            7)); // 7 test cases in test plan 1 (4,5,6,13,14,15,16)
  }

  @Test
  void getTestCasesByTestPlanIdAndFolderIdCriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan and folder
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "1")
            .param("filter.eq.testFolderId", "7")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(
            4)); // 4 test cases in test plan 1 and folder 7 (13,14,15,16)
  }

  @Test
  void getTestCasesByTestPlanIdAndSearchCriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan and search
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "1")
            .param("filter.fts.search", "Test Case 5")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(
            1)); // 1 test case with "Test Case 5" in name in test plan 1
  }

  @Test
  void getTestCasesByAllThreeCriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan, folder, and search
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "1")
            .param("filter.eq.testFolderId", "7")
            .param("filter.fts.search", "Login")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(
            jsonPath("$.content.length()").value(1)); // 1 test case matching all criteria (15)
  }

  @Test
  void getTestCasesByNonExistentTestPlanIdIntegrationTest() throws Exception {
    // When/Then - Filter by non-existent test plan
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "999")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(
            jsonPath("$.content.length()").value(0)); // 0 test cases for non-existent test plan
  }

  @Test
  void getTestCasesByTestPlanId2CriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan 2
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "2")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(
            jsonPath("$.content.length()").value(5)); // 5 test cases in test plan 2 (7,8,9,15,19)
  }

  @Test
  void getTestCasesByTestPlanId3CriteriaIntegrationTest() throws Exception {
    // When/Then - Filter by test plan 3
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "3")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(
            jsonPath("$.content.length()").value(4)); // 4 test cases in test plan 3 (10,11,12,20)
  }

  @Test
  void getTestCasesByTestPlanIdWithComplexSearchIntegrationTest() throws Exception {
    // When/Then - Complex search with test plan filter
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("testPlanId", "4")
            .param("testFolderId", "7")
            .param("search", "Test")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray());
  }

  @Test
  void getTestCasesByDifferentTestPlanAndFolderCombinationsIntegrationTest() throws Exception {
    // Test Plan 2 + Folder 8 should return test case 19
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "2")
            .param("filter.eq.testFolderId", "8")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(1)); // test case 19

    // Test Plan 3 + Folder 8 should return test case 20
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testPlanId", "3")
            .param("filter.eq.testFolderId", "8")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(1)); // test case 20
  }

  @Test
  void duplicateTestCasesIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(4L, 5L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // Get initial count of test cases
    long initialCount = testCaseRepository.count();

    // When
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(10L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(2))
        .andReturn();

    // Then - Verify new test cases were created
    long finalCount = testCaseRepository.count();
    assertEquals(initialCount + 2, finalCount);

    var responseBody = result.getResponse().getContentAsString();

    var batchDuplicateResponse = mapper.readValue(responseBody, BatchDuplicateTestCasesRS.class);

    assertEquals(10L, batchDuplicateResponse.getTestFolderId());
    assertEquals(2, batchDuplicateResponse.getTestCases().size());

    var duplicatedTestCases = testCaseRepository.findAllById(
        batchDuplicateResponse.getTestCases().stream().map(TmsTestCaseRS::getId).toList()
    );

    assertFalse(duplicatedTestCases.isEmpty());
    assertEquals(2, duplicatedTestCases.size());
    duplicatedTestCases.forEach(testCase -> {
      assertEquals(10L, testCase.getTestFolder().getId());
    });
  }

  @Test
  void duplicateTestCaseWithRequirements_CopyGetsNewRequirementIds() throws Exception {
    var originalId = createTextTestCaseWithTwoRequirements(7L);
    var originalRequirements = findRequirementsOfTestCase(originalId);

    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(List.of(originalId))
        .build();
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType("application/json")
                .content(mapper.writeValueAsString(duplicateRequest))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    var copy = mapper.readValue(result.getResponse().getContentAsString(),
        BatchDuplicateTestCasesRS.class).getTestCases().getFirst();
    var copyId = copy.getId();

    assertNotEquals(originalId, copyId);
    var copyRequirements = findRequirementsOfTestCase(copyId);
    assertRequirementsCopied(originalRequirements, copyRequirements);
    // The response carries the copied requirements, not an empty list
    var responseRequirements = copy.getManualScenario().getRequirements();
    assertEquals(2, responseRequirements.size());
    assertEquals(copyRequirements.get(0)[0], responseRequirements.get(0).getId());
    assertEquals(copyRequirements.get(1)[0], responseRequirements.get(1).getId());
    // The original keeps its requirements unchanged
    var originalAfter = findRequirementsOfTestCase(originalId);
    assertEquals(originalRequirements.get(0)[0], originalAfter.get(0)[0]);
    assertEquals(originalRequirements.get(1)[0], originalAfter.get(1)[0]);
  }

  @Test
  void duplicateSingleTestCaseIntegrationTest() throws Exception {
    // Given
    List<Long> testCaseIds = List.of(6L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // Get original test case for comparison
    Optional<TmsTestCase> originalTestCase = testCaseRepository.findById(6L);
    assertTrue(originalTestCase.isPresent());

    // When
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(10L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].testFolder").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").value(duplicateRequest.getTestFolderId()));
  }

  @Test
  void duplicateTestCasesWithManualScenarioIntegrationTest() throws Exception {
    // Given - test case 17 has a text manual scenario
    List<Long> testCaseIds = List.of(17L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(10L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].testFolder").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").value(duplicateRequest.getTestFolderId()))
        .andExpect(jsonPath("$.testCases[0].manualScenario").exists())
        .andExpect(jsonPath("$.testCases[0].manualScenario.manualScenarioType").value("TEXT"))
        .andReturn();

    var responseBody = result.getResponse().getContentAsString();

    var batchDuplicateResponse = mapper.readValue(responseBody, BatchDuplicateTestCasesRS.class);

    assertEquals(10L, batchDuplicateResponse.getTestFolderId());
    assertEquals(1, batchDuplicateResponse.getTestCases().size());

    // Then - Verify duplicated test case has manual scenario
    var duplicatedTestCases = testCaseRepository.findAllById(
        batchDuplicateResponse.getTestCases().stream().map(TmsTestCaseRS::getId).toList()
    );

    assertEquals(1, duplicatedTestCases.size());

    var defaultVersion = tmsTestCaseVersionRepository
        .findDefaultVersionByTestCaseId(duplicatedTestCases.getFirst().getId());

    assertTrue(defaultVersion.isPresent());
    assertNotNull(defaultVersion.get().getManualScenario());
    assertNotNull(defaultVersion.get().getManualScenario().getTextScenario());
  }

  @Test
  void duplicateTestCasesWithStepsManualScenarioIntegrationTest() throws Exception {
    // Given - test case 34 has a steps manual scenario
    List<Long> testCaseIds = List.of(34L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolder(NewTestFolderRQ.builder()
            .name("new parent folder from test case duplication")
            .parentTestFolderId(10L)
            .build())
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").exists())
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].manualScenario").exists())
        .andExpect(jsonPath("$.testCases[0].manualScenario.manualScenarioType").value("STEPS"))
        .andExpect(jsonPath("$.testCases[0].testFolder").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").exists())
        .andReturn();

    var responseBody = result.getResponse().getContentAsString();

    var batchDuplicateResponse = mapper.readValue(responseBody, BatchDuplicateTestCasesRS.class);

    assertNotNull(batchDuplicateResponse.getTestFolderId());
    assertEquals(1, batchDuplicateResponse.getTestCases().size());

    // Then - Verify duplicated test case has manual scenario
    var duplicatedTestCases = testCaseRepository.findAllById(
        batchDuplicateResponse.getTestCases().stream().map(TmsTestCaseRS::getId).toList()
    );

    assertEquals(1, duplicatedTestCases.size());

    var testFolder = tmsTestFolderRepository.findById(
        duplicatedTestCases.getFirst().getTestFolder().getId());
    assertTrue(testFolder.isPresent());
    assertEquals("new parent folder from test case duplication", testFolder.get().getName());
    assertEquals(10L, testFolder.get().getParentTestFolder().getId());

    var defaultVersion = tmsTestCaseVersionRepository
        .findDefaultVersionByTestCaseId(duplicatedTestCases.getFirst().getId());

    assertTrue(defaultVersion.isPresent());
    assertNotNull(defaultVersion.get().getManualScenario());
    assertNotNull(defaultVersion.get().getManualScenario().getStepsScenario());
    assertThat(defaultVersion.get().getManualScenario().getStepsScenario().getSteps())
        .isNotNull()
        .isNotEmpty();
  }

  @Test
  void duplicateTestCasesWithEmptyIdsIntegrationTest() throws Exception {
    // Given
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(Collections.emptyList())
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When/Then - should return bad request due to @NotEmpty validation
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void duplicateTestCasesWithNullIdsIntegrationTest() throws Exception {
    // Given - create request with null testCaseIds
    String jsonContent = "{\"testCaseIds\": null}";

    // When/Then - should return bad request due to @NotNull validation
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void duplicateTestCasesWithNonExistentIdsIntegrationTest() throws Exception {
    // Given
    List<Long> nonExistentIds = List.of(999L, 1000L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(nonExistentIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When/Then - should return not found for non-existent test cases
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(
            containsString("Test Cases with ids: [999, 1000]")));
  }

  @Test
  void duplicateTestCasesWithMixedExistingAndNonExistentIdsIntegrationTest() throws Exception {
    // Given
    List<Long> mixedIds = List.of(4L, 999L); // 4L exists, 999L doesn't
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testCaseIds(mixedIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When/Then - should return not found for non-existent test cases
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Cases with ids: [999]")));
  }

  @Test
  void duplicateTestCasesWithMalformedJsonIntegrationTest() throws Exception {
    // Given - malformed JSON
    String malformedJson = "{\"testCaseIds\": [4, 5";

    // When/Then - should return bad request due to malformed JSON
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(malformedJson)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void duplicateTestCasesWithTagsInDefaultProjectIntegrationTest() throws Exception {
    // Given - test case 36 has tags
    List<Long> testCaseIds = List.of(36L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(11L)
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // Get original test case tags
    var originalTags = testCaseAttributeRepository.findAllById_TestCaseId(4L);

    // When
    var result = mockMvc.perform(
            post("/v1/project/" + DEFAULT_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(11L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andReturn();

    entityManager.clear();

    // Then - Verify duplicated test case has same tags
    var responseBody = result.getResponse().getContentAsString();

    var batchDuplicateResponse = mapper.readValue(responseBody, BatchDuplicateTestCasesRS.class);

    assertEquals(11L, batchDuplicateResponse.getTestFolderId());
    assertEquals(1, batchDuplicateResponse.getTestCases().size());

    var duplicatedTestCases = testCaseRepository.findAllById(
        batchDuplicateResponse.getTestCases().stream().map(TmsTestCaseRS::getId).toList()
    );

    assertEquals(1, duplicatedTestCases.size());

    var duplicatedAttributes = batchDuplicateResponse.getTestCases().getFirst().getAttributes();

    assertEquals(originalTags.size(), duplicatedAttributes.size());
  }

  @Test
  void duplicateTestCasesInDefaultProjectIntegrationTest() throws Exception {
    // Given - use test case from default project (ids starting from higher numbers based on SQL)
    List<Long> testCaseIds = List.of(35L);
    BatchDuplicateTestCasesRQ duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(11L)
        .testCaseIds(testCaseIds)
        .build();

    String jsonContent = mapper.writeValueAsString(duplicateRequest);

    // When
    mockMvc.perform(post("/v1/project/" + DEFAULT_PROJECT_KEY + "/tms/test-case/batch/duplicate")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(11L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].testFolder").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").exists())
        .andExpect(jsonPath("$.testCases[0].testFolder.id").value(duplicateRequest.getTestFolderId()));
  }

  @Test
  void createTestCaseWithTextScenarioAttachments_ShouldMakeAttachmentsPermanent() throws Exception {
    // Given uploaded attachments
    var attachment1 = uploadTestAttachment("scenario-attachment-1.pdf", "application/pdf");
    var attachment2 = uploadTestAttachment("scenario-attachment-2.jpg", "image/jpeg");

    var attachmentRQ1 = new TmsManualScenarioAttachmentRQ();
    attachmentRQ1.setId(String.valueOf(attachment1.getId()));

    var attachmentRQ2 = new TmsManualScenarioAttachmentRQ();
    attachmentRQ2.setId(String.valueOf(attachment2.getId()));

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Test instructions with attachments")
        .expectedResult("Expected result")
        .attachments(List.of(attachmentRQ1, attachmentRQ2))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Text Scenario and Attachments")
        .description("Description for test case with attachments")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating test case
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Text Scenario and Attachments"))
        .andExpect(jsonPath("$.manualScenario.attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.attachments.length()").value(2));

    // Then verify attachments TTL was removed (made permanent)
    var persistedAttachment1 = tmsAttachmentRepository.findById(attachment1.getId());
    var persistedAttachment2 = tmsAttachmentRepository.findById(attachment2.getId());

    assertTrue(persistedAttachment1.isPresent());
    assertTrue(persistedAttachment2.isPresent());
    assertNull(persistedAttachment1.get().getExpiresAt()); // TTL should be removed
    assertNull(persistedAttachment2.get().getExpiresAt()); // TTL should be removed
  }

  @Test
  void createTestCaseWithStepsScenarioAttachments_ShouldMakeAttachmentsPermanent()
      throws Exception {
    // Given uploaded attachments for steps
    var stepAttachment1 = uploadTestAttachment("step1-attachment.docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    var stepAttachment2 = uploadTestAttachment("step2-attachment.png", "image/png");

    var stepAttachmentRQ1 = new TmsManualScenarioAttachmentRQ();
    stepAttachmentRQ1.setId(String.valueOf(stepAttachment1.getId()));

    var stepAttachmentRQ2 = new TmsManualScenarioAttachmentRQ();
    stepAttachmentRQ2.setId(String.valueOf(stepAttachment2.getId()));

    var step1 = TmsStepRQ.builder()
        .instructions("Step 1 instructions")
        .expectedResult("Step 1 expected result")
        .attachments(List.of(stepAttachmentRQ1))
        .build();

    var step2 = TmsStepRQ.builder()
        .instructions("Step 2 instructions")
        .expectedResult("Step 2 expected result")
        .attachments(List.of(stepAttachmentRQ2))
        .build();

    var manualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .steps(List.of(step1, step2))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Steps and Attachments")
        .description("Description for test case with step attachments")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating a test case
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Steps and Attachments"))
        .andExpect(jsonPath("$.manualScenario.steps").isArray())
        .andExpect(jsonPath("$.manualScenario.steps.length()").value(2));
  }

  @Test
  void updateTestCaseWithAttachments_ShouldMakeNewAttachmentsPermanent() throws Exception {
    // Given new attachment for update
    var newAttachment = uploadTestAttachment("updated-attachment.pdf", "application/pdf");

    var attachmentRQ = new TmsManualScenarioAttachmentRQ();
    attachmentRQ.setId(String.valueOf(newAttachment.getId()));

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Updated instructions with new attachment")
        .expectedResult("Updated expected result")
        .attachments(List.of(attachmentRQ))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Updated Test Case 17 with Attachments")
        .description("Updated description")
        .testFolderId(7L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When updating existing test case
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/17")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Test Case 17 with Attachments"));

    // Then verify attachment TTL was removed
    var persistedAttachment = tmsAttachmentRepository.findById(newAttachment.getId());
    assertTrue(persistedAttachment.isPresent());
    assertNull(persistedAttachment.get().getExpiresAt());
  }

  @Test
  void duplicateTestCaseWithTextManualScenarioAttachments_ShouldDuplicateAttachments()
      throws Exception {
    // Given test case with attachments created first
    var originalAttachment = uploadTestAttachment("original-attachment.txt", "text/plain");

    var attachmentRQ = new TmsManualScenarioAttachmentRQ();
    attachmentRQ.setId(String.valueOf(originalAttachment.getId()));

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Original instructions with attachment")
        .expectedResult("Original expected result")
        .attachments(List.of(attachmentRQ))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Original Test Case with Attachment")
        .description("Original description")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    var createResult = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(testCaseRQ))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    var createdTestCase = mapper.readValue(createResult.getResponse().getContentAsString(),
        TmsTestCaseRS.class);

    // When duplicating test case
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(List.of(createdTestCase.getId()))
        .build();

    var duplicateResult = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(duplicateRequest))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(10L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].manualScenario.attachments").isArray())
        .andExpect(jsonPath("$.testCases[0].manualScenario.attachments.length()").value(1))
        .andReturn();

    entityManager.clear();

    // Then verify attachment was duplicated
    var duplicateResponse = mapper.readValue(duplicateResult.getResponse().getContentAsString(),
        BatchDuplicateTestCasesRS.class);

    assertEquals(10L, duplicateResponse.getTestFolderId());
    assertEquals(1, duplicateResponse.getTestCases().size());

    var textManualScenarioRS = (TmsTextManualScenarioRS) duplicateResponse.getTestCases()
        .getFirst().getManualScenario();

    var duplicatedAttachmentId = Long.valueOf(
        textManualScenarioRS.getAttachments().getFirst().getId());

    var duplicatedAttachment = tmsAttachmentRepository.findById(duplicatedAttachmentId);

    assertTrue(duplicatedAttachment.isPresent());
    assertNotEquals(originalAttachment.getId(), duplicatedAttachment.get().getId());
    assertNull(duplicatedAttachment.get().getExpiresAt()); // Should be permanent
  }

  @Test
  void createTestCaseWithInvalidAttachmentId_ShouldIgnoreInvalidAttachments() throws Exception {
    // Given non-existent attachment ID
    var invalidAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    invalidAttachmentRQ.setId("999999");

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .attachments(List.of(invalidAttachmentRQ))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Invalid Attachment")
        .description("Description")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating test case with invalid attachment ID
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Invalid Attachment"));
    // Invalid attachments should be silently ignored, test case should still be created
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
  void createTestCaseWithPreconditionsAttachments_ShouldMakeAttachmentsPermanent()
      throws Exception {
    // Given uploaded preconditions attachments
    var preconditionsAttachment1 = uploadTestAttachment("preconditions1.xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    var preconditionsAttachment2 = uploadTestAttachment("preconditions2.pdf", "application/pdf");

    var preconditionsAttachmentRQ1 = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ1.setId(String.valueOf(preconditionsAttachment1.getId()));

    var preconditionsAttachmentRQ2 = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ2.setId(String.valueOf(preconditionsAttachment2.getId()));

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Test preconditions with multiple attachments")
        .attachments(List.of(preconditionsAttachmentRQ1, preconditionsAttachmentRQ2))
        .build();

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .preconditions(preconditionsRQ)
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Multiple Preconditions Attachments")
        .description("Description for test case with multiple preconditions attachments")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating test case
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Multiple Preconditions Attachments"))
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments.length()").value(2));

    // Then verify preconditions attachments TTL was removed
    var persistedAttachment1 = tmsAttachmentRepository.findById(preconditionsAttachment1.getId());
    var persistedAttachment2 = tmsAttachmentRepository.findById(preconditionsAttachment2.getId());

    assertTrue(persistedAttachment1.isPresent());
    assertTrue(persistedAttachment2.isPresent());
    assertNull(persistedAttachment1.get().getExpiresAt()); // TTL should be removed
    assertNull(persistedAttachment2.get().getExpiresAt()); // TTL should be removed
  }

  @Test
  void createTestCaseWithStepsScenarioAndPreconditionsAttachments_ShouldMakeAllAttachmentsPermanent()
      throws Exception {
    // Given uploaded attachments for both steps and preconditions
    var stepAttachment = uploadTestAttachment("step-attachment.png", "image/png");
    var preconditionsAttachment = uploadTestAttachment("preconditions-doc.docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    var stepAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    stepAttachmentRQ.setId(String.valueOf(stepAttachment.getId()));

    var preconditionsAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ.setId(String.valueOf(preconditionsAttachment.getId()));

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Prerequisites with attachment")
        .attachments(List.of(preconditionsAttachmentRQ))
        .build();

    var step1 = TmsStepRQ.builder()
        .instructions("Step with attachment")
        .expectedResult("Step should complete successfully")
        .attachments(List.of(stepAttachmentRQ))
        .build();

    var manualScenarioRQ = TmsStepsManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.STEPS)
        .preconditions(preconditionsRQ)
        .steps(List.of(step1))
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Steps and Preconditions Attachments")
        .description("Test case with attachments in both steps and preconditions")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating a test case
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Steps and Preconditions Attachments"))
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments.length()").value(1))
        .andExpect(jsonPath("$.manualScenario.steps").isArray())
        .andExpect(jsonPath("$.manualScenario.steps[0].attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.steps[0].attachments.length()").value(1));

    // Then verify all attachments TTL was removed
    var persistedStepAttachment = tmsAttachmentRepository.findById(stepAttachment.getId());
    var persistedPreconditionsAttachment = tmsAttachmentRepository.findById(
        preconditionsAttachment.getId());

    assertTrue(persistedStepAttachment.isPresent());
    assertTrue(persistedPreconditionsAttachment.isPresent());
    assertNull(persistedStepAttachment.get().getExpiresAt()); // TTL should be removed
    assertNull(persistedPreconditionsAttachment.get().getExpiresAt()); // TTL should be removed
  }

  @Test
  void updateTestCaseWithPreconditionsAttachments_ShouldMakeNewAttachmentsPermanent()
      throws Exception {
    // Given new preconditions attachment for update
    var newPreconditionsAttachment = uploadTestAttachment("updated-preconditions.txt",
        "text/plain");

    var preconditionsAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ.setId(String.valueOf(newPreconditionsAttachment.getId()));

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Updated preconditions with new attachment")
        .attachments(List.of(preconditionsAttachmentRQ))
        .build();

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Updated instructions")
        .expectedResult("Updated expected result")
        .preconditions(preconditionsRQ)
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Updated Test Case 18 with Preconditions Attachments")
        .description("Updated description")
        .testFolderId(6L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When updating existing test case
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/18")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Test Case 18 with Preconditions Attachments"))
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments.length()").value(1));

    // Then verify preconditions attachment TTL was removed
    var persistedAttachment = tmsAttachmentRepository.findById(newPreconditionsAttachment.getId());
    assertTrue(persistedAttachment.isPresent());
    assertNull(persistedAttachment.get().getExpiresAt());
  }

  @Test
  void duplicateTestCaseWithPreconditionsAttachments_ShouldDuplicatePreconditionsAttachments()
      throws Exception {
    // Given test case with preconditions attachments created first
    var originalPreconditionsAttachment = uploadTestAttachment("original-preconditions.json",
        "application/json");

    var preconditionsAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ.setId(String.valueOf(originalPreconditionsAttachment.getId()));

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Original preconditions with attachment for duplication")
        .attachments(List.of(preconditionsAttachmentRQ))
        .build();

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Original instructions")
        .expectedResult("Original expected result")
        .preconditions(preconditionsRQ)
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Original Test Case with Preconditions Attachment")
        .description("Original description")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    var createResult = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(testCaseRQ))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    var createdTestCase = mapper.readValue(createResult.getResponse().getContentAsString(),
        TmsTestCaseRS.class);

    // When duplicating a test case
    var duplicateRequest = BatchDuplicateTestCasesRQ.builder()
        .testFolderId(10L)
        .testCaseIds(List.of(createdTestCase.getId()))
        .build();

    var duplicateResult = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(duplicateRequest))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testFolderId").value(10L))
        .andExpect(jsonPath("$.testCases").isArray())
        .andExpect(jsonPath("$.testCases.length()").value(1))
        .andExpect(jsonPath("$.testCases[0].manualScenario.preconditions.attachments").isArray())
        .andExpect(jsonPath("$.testCases[0].manualScenario.preconditions.attachments.length()").value(1))
        .andReturn();

    // Then verify preconditions attachment was duplicated
    var duplicateResponse = mapper.readValue(duplicateResult.getResponse().getContentAsString(),
        BatchDuplicateTestCasesRS.class);

    assertEquals(10L, duplicateResponse.getTestFolderId());
    assertEquals(1, duplicateResponse.getTestCases().size());

    var duplicatedAttachmentId = Long.valueOf(duplicateResponse.getTestCases().getFirst()
        .getManualScenario().getPreconditions().getAttachments().getFirst().getId());

    entityManager.clear();

    var duplicatedAttachment = tmsAttachmentRepository.findById(duplicatedAttachmentId);
    assertTrue(duplicatedAttachment.isPresent());
    assertNotEquals(originalPreconditionsAttachment.getId(), duplicatedAttachment.get().getId());
    assertNull(duplicatedAttachment.get().getExpiresAt()); // Should be permanent
  }

  @Test
  void patchTestCaseWithPreconditionsAttachments_ShouldAddNewAttachments() throws Exception {
    // Given existing test case and new preconditions attachment
    var newPreconditionsAttachment = uploadTestAttachment("patched-preconditions.zip",
        "application/zip");

    var preconditionsAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    preconditionsAttachmentRQ.setId(String.valueOf(newPreconditionsAttachment.getId()));

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Patched preconditions with attachment")
        .attachments(List.of(preconditionsAttachmentRQ))
        .build();

    var patchRequest = TmsTestCaseRQ.builder()
        .manualScenario(TmsTextManualScenarioRQ
            .builder()
            .manualScenarioType(TmsManualScenarioType.TEXT)
            .preconditions(preconditionsRQ)
            .build())
        .build();

    // When patching existing test case
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/17")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(patchRequest))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments").isArray())
        .andExpect(jsonPath("$.manualScenario.preconditions.attachments.length()").value(1));

    // Then verify preconditions attachment TTL was removed
    var persistedAttachment = tmsAttachmentRepository.findById(newPreconditionsAttachment.getId());
    assertTrue(persistedAttachment.isPresent());
    assertNull(persistedAttachment.get().getExpiresAt());
  }

  @Test
  void createTestCaseWithInvalidPreconditionsAttachmentId_ShouldIgnoreInvalidAttachments()
      throws Exception {
    // Given non-existent preconditions attachment ID
    var invalidPreconditionsAttachmentRQ = new TmsManualScenarioAttachmentRQ();
    invalidPreconditionsAttachmentRQ.setId("999888");

    var preconditionsRQ = TmsManualScenarioPreconditionsRQ.builder()
        .value("Preconditions with invalid attachment")
        .attachments(List.of(invalidPreconditionsAttachmentRQ))
        .build();

    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .instructions("Test instructions")
        .expectedResult("Expected result")
        .preconditions(preconditionsRQ)
        .build();

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case With Invalid Preconditions Attachment")
        .description("Description")
        .testFolderId(3L)
        .manualScenario(manualScenarioRQ)
        .build();

    // When creating test case with invalid preconditions attachment ID
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Test Case With Invalid Preconditions Attachment"))
        .andExpect(jsonPath("$.manualScenario.preconditions.value").value(
            "Preconditions with invalid attachment"));
    // Invalid preconditions attachments should be silently ignored, test case should still be created
  }

  @Test
  void getTestCaseByIdWithLastExecutionIntegrationTest() throws Exception {
    // Given - test case 100 has last execution with start_time = 1696579200000 (timestamp)

    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/100")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(100L))
        .andExpect(jsonPath("$.name").value("Test Case with Last Execution"))
        .andExpect(jsonPath("$.lastExecutionAt").isNotEmpty()); // Latest execution
  }

  @Test
  void getTestCasesByCriteriaWithLastExecutionIntegrationTest() throws Exception {
    // When/Then - Get test cases with last executions
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(4))
        .andExpect(jsonPath("$.content[?(@.id == 100)].lastExecutionAt").isNotEmpty())
        .andExpect(jsonPath("$.content[?(@.id == 101)].lastExecutionAt").isNotEmpty())
        .andExpect(jsonPath("$.content[?(@.id == 102)].lastExecutionAt").doesNotExist())
        .andExpect(jsonPath("$.content[?(@.id == 103)].lastExecutionAt").isNotEmpty());
  }

  @Test
  void getTestCasesSortedByPriorityRankDescIntegrationTest() throws Exception {
    // Given - 100 HIGH, 101 MEDIUM, 102 LOW, 103 HIGH; equal ranks are ordered by id
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .param("sort", "priorityRank,DESC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(100, 103, 101, 102)));
  }

  @Test
  void getTestCasesSortedByPriorityRankAscIntegrationTest() throws Exception {
    // Alphabetical order would be HIGH, HIGH, LOW, MEDIUM
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .param("sort", "priorityRank,ASC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].priority", contains("LOW", "MEDIUM", "HIGH", "HIGH")))
        .andExpect(jsonPath("$.content[*].id", contains(102, 101, 100, 103)));
  }

  @Test
  void getTestCasesSortedByPriorityRankWithPriorityFilterAndPagingIntegrationTest()
      throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .param("filter.in.priority", "HIGH,LOW")
            .param("sort", "priorityRank,DESC")
            .param("offset", "1")
            .param("limit", "2")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(103, 102)))
        .andExpect(jsonPath("$.page.totalElements").value(3));
  }

  @Test
  void getTestCasesSortedByLastExecutionDescIntegrationTest() throws Exception {
    // Given - latest executions: 103 (2023-10-08), 101 (2023-10-07), 100 (2023-10-06), 102 none
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .param("sort", "lastExecutionAt,DESC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(103, 101, 100, 102)));
  }

  @Test
  void getTestCasesSortedByLastExecutionAscIntegrationTest() throws Exception {
    // A test case without executions counts as the oldest
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.id", "100,101,102,103")
            .param("sort", "lastExecutionAt,ASC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(102, 100, 101, 103)))
        .andExpect(jsonPath("$.page.totalElements").value(4));
  }

  @Test
  void getTestCaseByIdWithoutExecutionIntegrationTest() throws Exception {
    // Given - test case 102 has no executions

    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/102")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(102L))
        .andExpect(jsonPath("$.name").value("Test Case without Execution"))
        .andExpect(jsonPath("$.lastExecutionAt").doesNotExist()); // No execution
  }

  @Test
  void patchTestCaseWithLastExecutionIntegrationTest() throws Exception {
    // Given
    var testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setDescription("Patched description for test case with execution");

    String jsonContent = mapper.writeValueAsString(testCaseRQ);

    // When
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/101")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(101L))
        .andExpect(
            jsonPath("$.description").value("Patched description for test case with execution"))
        .andExpect(
            jsonPath("$.lastExecutionAt").isNotEmpty()); // Should have the latest execution
  }

  // ---- Custom order (sort=position) ----

  private static final String ORDER_FILL = "/db/tms/tms-test-case/tms-test-case-order-fill.sql";

  private void reorder(long folderId, BatchReorderTestCasesRQ rq, int expectedStatus)
      throws Exception {
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/" + folderId
            + "/test-case/order")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(rq))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().is(expectedStatus));
  }

  private void expectCustomOrder(long folderId, Integer... ids) throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", String.valueOf(folderId))
            .param("sort", "position,ASC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(ids)));
  }

  private Long positionOf(long testCaseId) {
    entityManager.flush();
    entityManager.clear();
    return testCaseRepository.findById(testCaseId).orElseThrow().getPosition();
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void customOrderWithoutPositionsFollowsCreationOrderIntegrationTest() throws Exception {
    expectCustomOrder(60, 600, 601, 602, 603);
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void reorderMovesTestCaseBeforeAnchorIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);

    expectCustomOrder(60, 603, 600, 601, 602);
    assertEquals(1L, positionOf(603));
    assertEquals(4L, positionOf(602));
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void reorderMovesSeveralTestCasesAsBlockAfterAnchorIntegrationTest() throws Exception {
    // Request order 602, 600; the block keeps the current order 600, 602
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(602L, 600L)).afterTestCaseId(603L).build(), 204);

    expectCustomOrder(60, 601, 603, 600, 602);

    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(600L)).beforeTestCaseId(601L).build(), 204);

    expectCustomOrder(60, 600, 601, 603, 602);
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void createdTestCaseGoesToEndOfCustomOrderIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);

    var testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Order Case New");
    testCaseRQ.setTestFolderId(60L);
    var response = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    var newId = mapper.readValue(response, TmsTestCaseRS.class).getId();

    expectCustomOrder(60, 603, 600, 601, 602, newId.intValue());
    assertNull(positionOf(newId));
  }

  private void batchMove(long folderId, Long... testCaseIds) throws Exception {
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(BatchPatchTestCasesRQ.builder()
                .testCaseIds(List.of(testCaseIds)).testFolderId(folderId).build()))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void batchMoveToReorderedFolderGoesToEndIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);

    // 604 moves in from folder 61; 601 is already in folder 60 and keeps its place
    batchMove(60, 604L, 601L);

    expectCustomOrder(60, 603, 600, 601, 602, 604);
    assertEquals(5L, positionOf(604));
    assertEquals(3L, positionOf(601));
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void batchMoveToNotReorderedFolderGoesToEndIntegrationTest() throws Exception {
    // Folder 61 was never reordered; 600 and 602 are older than 604 but still go after it,
    // in request order
    batchMove(61, 602L, 600L);

    expectCustomOrder(61, 604, 602, 600);
    assertEquals(1L, positionOf(604));
    assertEquals(3L, positionOf(600));
    expectCustomOrder(60, 601, 603);
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void movedInTestCaseGoesBeforeTestCasesCreatedLaterIntegrationTest() throws Exception {
    batchMove(61, 600L);

    var testCaseRQ = new TmsTestCaseRQ();
    testCaseRQ.setName("Order Case New");
    testCaseRQ.setTestFolderId(61L);
    var response = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    var newId = mapper.readValue(response, TmsTestCaseRS.class).getId();

    expectCustomOrder(61, 604, 600, newId.intValue());
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void patchKeepsPositionUnlessFolderChangesIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);

    var rename = new TmsTestCaseRQ();
    rename.setName("Order Case D renamed");
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/603")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(rename))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
    assertEquals(1L, positionOf(603));

    var move = new TmsTestCaseRQ();
    move.setTestFolderId(61L);
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/603")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(move))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Order Case D renamed"));
    // A moved test case goes strictly to the end of the target folder, also after the older
    // test cases without a position
    assertEquals(2L, positionOf(603));
    expectCustomOrder(61, 604, 603);
    expectCustomOrder(60, 600, 601, 602);
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void putToAnotherFolderGoesToEndIntegrationTest() throws Exception {
    var update = new TmsTestCaseRQ();
    update.setName("Order Case A moved");
    update.setPriority("HIGH");
    update.setTestFolderId(61L);
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/600")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(update))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Order Case A moved"));

    expectCustomOrder(61, 604, 600);
    assertEquals(2L, positionOf(600));
  }

  private List<Integer> duplicateTestCases(long folderId, Long... testCaseIds) throws Exception {
    var response = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/batch/duplicate")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(BatchDuplicateTestCasesRQ.builder()
                    .testCaseIds(List.of(testCaseIds)).testFolderId(folderId).build()))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    return mapper.readValue(response, BatchDuplicateTestCasesRS.class).getTestCases().stream()
        .map(testCase -> testCase.getId().intValue())
        .toList();
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void duplicatedTestCaseGoesToEndOfCustomOrderIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);

    var copies = duplicateTestCases(60, 600L);
    expectCustomOrder(60, 603, 600, 601, 602, copies.get(0));

    // Into another folder, also after a test case moved there before
    batchMove(61, 601L);
    var copiesInFolder61 = duplicateTestCases(61, 602L, 603L);
    expectCustomOrder(61, 604, 601, copiesInFolder61.get(0), copiesInFolder61.get(1));
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void duplicatedFolderKeepsCustomOrderIntegrationTest() throws Exception {
    // Custom order of folder 60: D, A, C, B (differs from creation order)
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(603L)).beforeTestCaseId(600L).build(), 204);
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(601L)).afterTestCaseId(602L).build(), 204);
    expectCustomOrder(60, 603, 600, 602, 601);

    var response = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/60/duplicate")
                .contentType(APPLICATION_JSON)
                .content(mapper.writeValueAsString(
                    TmsTestFolderRQ.builder().name("Order Folder copy").build()))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    var copiedFolderId = mapper.readTree(response).get("id").asLong();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderId", String.valueOf(copiedFolderId))
            .param("sort", "position,ASC")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].name",
            contains("Order Case D", "Order Case A", "Order Case C", "Order Case B")));
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void putInSameFolderKeepsPositionIntegrationTest() throws Exception {
    reorder(60, BatchReorderTestCasesRQ.builder()
        .testCaseIds(List.of(600L)).afterTestCaseId(603L).build(), 204);
    assertEquals(4L, positionOf(600));

    var update = new TmsTestCaseRQ();
    update.setName("Order Case A updated");
    update.setPriority("HIGH");
    update.setTestFolderId(60L);
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/600")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(update))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    assertEquals(4L, positionOf(600));
    expectCustomOrder(60, 601, 602, 603, 600);
  }

  @Test
  @Sql(ORDER_FILL)
  @SqlMergeMode(MergeMode.MERGE)
  void reorderRejectsInvalidRequestsIntegrationTest() throws Exception {
    // no anchor
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L)).build(), 400);
    // both anchors
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L))
        .beforeTestCaseId(601L).afterTestCaseId(602L).build(), 400);
    // anchor is one of the moved test cases
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L, 601L))
        .beforeTestCaseId(601L).build(), 400);
    // duplicates
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L, 600L))
        .beforeTestCaseId(601L).build(), 400);
    // moved test case from another folder
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(604L))
        .beforeTestCaseId(601L).build(), 400);
    // anchor from another folder
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L))
        .beforeTestCaseId(604L).build(), 400);
    // empty list
    reorder(60, BatchReorderTestCasesRQ.builder().testCaseIds(List.of())
        .beforeTestCaseId(601L).build(), 400);
    // unknown folder
    reorder(99999, BatchReorderTestCasesRQ.builder().testCaseIds(List.of(600L))
        .beforeTestCaseId(601L).build(), 404);

    expectCustomOrder(60, 600, 601, 602, 603);
  }

  @Test
  void createTestCaseWithoutRequirementIds_ServerMintsUuids() throws Exception {
    var testCaseId = createTextTestCase(7L, List.of(
        TmsRequirementRQ.builder().value("no-id-1").build(),
        TmsRequirementRQ.builder().value("no-id-2").build()));

    var requirements = findRequirementsOfTestCase(testCaseId);
    assertEquals(2, requirements.size());
    assertEquals("no-id-1", requirements.get(0)[1]);
    assertEquals("no-id-2", requirements.get(1)[1]);
    requirements.forEach(r -> assertTrue(((String) r[0]).matches(UUID_REGEX)));
    assertNotEquals(requirements.get(0)[0], requirements.get(1)[0]);
  }

  @Test
  void createTestCaseWithBlankRequirementId_TreatedAsAbsent() throws Exception {
    var json = "{\"name\":\"Blank req id " + UUID.randomUUID() + "\",\"testFolderId\":7,"
        + "\"manualScenario\":{\"manualScenarioType\":\"TEXT\",\"instructions\":\"i\","
        + "\"expectedResult\":\"e\",\"requirements\":[{\"id\":\"\",\"value\":\"blank-id\"}]}}";

    var result = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(json)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    var testCaseId = mapper.readValue(result.getResponse().getContentAsString(),
        TmsTestCaseRS.class).getId();

    var requirements = findRequirementsOfTestCase(testCaseId);
    assertEquals(1, requirements.size());
    assertTrue(((String) requirements.get(0)[0]).matches(UUID_REGEX));
  }

  @Test
  void createTestCaseWithRequirementIdOfAnotherTestCase_Conflict() throws Exception {
    var firstId = createTextTestCaseWithTwoRequirements(7L);
    var foreignId = (String) findRequirementsOfTestCase(firstId).get(0)[0];

    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Foreign req id " + UUID.randomUUID())
        .testFolderId(7L)
        .manualScenario(textScenario(
            List.of(TmsRequirementRQ.builder().id(foreignId).value("hijack").build())))
        .build();
    postTestCase(testCaseRQ).andExpect(status().isConflict());

    assertEquals("req-value-1", findRequirementsOfTestCase(firstId).get(0)[1]);
  }

  @Test
  void patchTestCaseAddingRequirementWithoutId_AppendsWithUuid() throws Exception {
    var testCaseId = createTextTestCaseWithTwoRequirements(7L);
    var before = findRequirementsOfTestCase(testCaseId);

    // PATCH sends the full set of requirements: the saved ones with their ids and a new one without
    var patchRQ = TmsTestCaseRQ.builder()
        .manualScenario(textScenario(List.of(
            TmsRequirementRQ.builder().id((String) before.get(0)[0]).value((String) before.get(0)[1])
                .build(),
            TmsRequirementRQ.builder().id((String) before.get(1)[0]).value((String) before.get(1)[1])
                .build(),
            TmsRequirementRQ.builder().value("appended").build())))
        .build();
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId)
            .contentType("application/json")
            .content(mapper.writeValueAsString(patchRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        // The response lists each kept requirement once, followed by the appended one
        .andExpect(jsonPath("$.manualScenario.requirements.length()").value(3))
        .andExpect(jsonPath("$.manualScenario.requirements[0].id").value(before.get(0)[0]))
        .andExpect(jsonPath("$.manualScenario.requirements[1].id").value(before.get(1)[0]))
        .andExpect(jsonPath("$.manualScenario.requirements[2].value").value("appended"));

    var after = findRequirementsOfTestCase(testCaseId);
    assertEquals(3, after.size());
    assertEquals(before.get(0)[0], after.get(0)[0]);
    assertEquals(before.get(1)[0], after.get(1)[0]);
    assertEquals("appended", after.get(2)[1]);
    assertTrue(((String) after.get(2)[0]).matches(UUID_REGEX));
  }

  @Test
  void putTestCaseResendingSameRequirementIds_KeepsIds() throws Exception {
    var testCaseId = createTextTestCaseWithTwoRequirements(7L);
    var before = findRequirementsOfTestCase(testCaseId);

    putTestCase(testCaseId, List.of(
        TmsRequirementRQ.builder().id((String) before.get(0)[0]).value("renamed-1").build(),
        TmsRequirementRQ.builder().id((String) before.get(1)[0]).value("renamed-2").build()));

    var after = findRequirementsOfTestCase(testCaseId);
    assertEquals(2, after.size());
    assertEquals(before.get(0)[0], after.get(0)[0]);
    assertEquals(before.get(1)[0], after.get(1)[0]);
    assertEquals("renamed-1", after.get(0)[1]);
    assertEquals("renamed-2", after.get(1)[1]);
  }

  @Test
  void putTestCaseWithRequirementIdsOmitted_ReplacesWithNewUuids() throws Exception {
    var testCaseId = createTextTestCaseWithTwoRequirements(7L);
    var before = findRequirementsOfTestCase(testCaseId);

    putTestCase(testCaseId, List.of(
        TmsRequirementRQ.builder().value("fresh-1").build(),
        TmsRequirementRQ.builder().value("fresh-2").build()));

    var after = findRequirementsOfTestCase(testCaseId);
    assertEquals(2, after.size());
    assertEquals("fresh-1", after.get(0)[1]);
    assertEquals("fresh-2", after.get(1)[1]);
    for (var row : after) {
      assertTrue(((String) row[0]).matches(UUID_REGEX));
      assertNotEquals(before.get(0)[0], row[0]);
      assertNotEquals(before.get(1)[0], row[0]);
    }
    var remainingOldRows = entityManager.createNativeQuery(
            "SELECT count(*) FROM tms_manual_scenario_requirement WHERE id IN (:ids)")
        .setParameter("ids", List.of(before.get(0)[0], before.get(1)[0]))
        .getSingleResult();
    assertEquals(0L, ((Number) remainingOldRows).longValue());
  }

  private TmsTextManualScenarioRQ textScenario(List<TmsRequirementRQ> requirements) {
    return TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .requirements(requirements)
        .instructions("instructions")
        .expectedResult("expected")
        .build();
  }

  private org.springframework.test.web.servlet.ResultActions postTestCase(TmsTestCaseRQ rq)
      throws Exception {
    return mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
        .contentType("application/json")
        .content(mapper.writeValueAsString(rq))
        .with(token(oAuthHelper.getSuperadminToken())));
  }

  private Long createTextTestCase(Long folderId, List<TmsRequirementRQ> requirements)
      throws Exception {
    var result = postTestCase(TmsTestCaseRQ.builder()
        .name("Test case " + UUID.randomUUID())
        .testFolderId(folderId)
        .manualScenario(textScenario(requirements))
        .build())
        .andExpect(status().isOk())
        .andReturn();
    return mapper.readValue(result.getResponse().getContentAsString(),
        TmsTestCaseRS.class).getId();
  }

  private void putTestCase(Long testCaseId, List<TmsRequirementRQ> requirements)
      throws Exception {
    var rq = TmsTestCaseRQ.builder()
        .name("Updated " + UUID.randomUUID())
        .testFolderId(7L)
        .manualScenario(textScenario(requirements))
        .build();
    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + testCaseId)
            .contentType("application/json")
            .content(mapper.writeValueAsString(rq))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  private Long createTextTestCaseWithTwoRequirements(Long folderId) throws Exception {
    var manualScenarioRQ = TmsTextManualScenarioRQ.builder()
        .manualScenarioType(TmsManualScenarioType.TEXT)
        .requirements(List.of(
            TmsRequirementRQ.builder().id(UUID.randomUUID().toString()).value("req-value-1")
                .build(),
            TmsRequirementRQ.builder().id(UUID.randomUUID().toString()).value("req-value-2")
                .build()))
        .instructions("instructions")
        .expectedResult("expected")
        .build();
    var testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test case with requirements " + UUID.randomUUID())
        .testFolderId(folderId)
        .manualScenario(manualScenarioRQ)
        .build();

    var result = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType("application/json")
            .content(mapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    return mapper.readValue(result.getResponse().getContentAsString(),
        TmsTestCaseRS.class).getId();
  }

  /**
   * Returns (id, value) of the requirements of a test case, ordered by number.
   */
  @SuppressWarnings("unchecked")
  private List<Object[]> findRequirementsOfTestCase(Long testCaseId) {
    entityManager.flush();
    return entityManager.createNativeQuery(
            "SELECT r.id, r.value FROM tms_manual_scenario_requirement r "
                + "JOIN tms_manual_scenario ms ON ms.id = r.manual_scenario_id "
                + "JOIN tms_test_case_version v ON v.id = ms.test_case_version_id "
                + "WHERE v.test_case_id = :testCaseId ORDER BY r.number")
        .setParameter("testCaseId", testCaseId)
        .getResultList();
  }

  private void assertRequirementsCopied(List<Object[]> original, List<Object[]> copy) {
    assertEquals(2, original.size());
    assertEquals(2, copy.size());
    for (int i = 0; i < 2; i++) {
      assertEquals(original.get(i)[1], copy.get(i)[1]);
      assertNotEquals(original.get(i)[0], copy.get(i)[0]);
    }
    assertEquals("req-value-1", original.get(0)[1]);
    assertEquals("req-value-2", original.get(1)[1]);
  }

  // --- Filter by requirement (EPMRPP-123492) ---

  /**
   * Adds requirements: TC4 (folder 4, HIGH) a link with the id, TC7 (folder 4, LOW) the id in lower case, TC5 (folder
   * 5, MEDIUM) another id, and the non-default version of TC18 the id.
   */
  private void insertRequirementFilterData() {
    insertRequirement("REQ-F-1", "https://www.jira.example.com/browse/EPMRPP-123492", 1);
    insertRequirement("REQ-F-2", "epmrpp-123492 login flow", 4);
    insertRequirement("REQ-F-3", "EPMRPP-999", 2);
    insertRequirement("REQ-F-4", "EPMRPP-123492", 16);
  }

  private void insertRequirement(String id, String value, long manualScenarioId) {
    entityManager.createNativeQuery(
            "INSERT INTO tms_manual_scenario_requirement (id, value, manual_scenario_id, number)"
                + " VALUES (:id, :value, :scenarioId, 100)")
        .setParameter("id", id)
        .setParameter("value", value)
        .setParameter("scenarioId", manualScenarioId)
        .executeUpdate();
  }

  @Test
  void getTestCasesByRequirement_ContainsIgnoringCase_DefaultVersionOnly() throws Exception {
    insertRequirementFilterData();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "EPMRPP-123492")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(4, 7)));
  }

  @Test
  void getTestCasesByRequirement_SeveralValues_CombinedWithOr() throws Exception {
    insertRequirementFilterData();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "EPMRPP-123492", " epmrpp-999 ", "", "EPMRPP-999")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(jsonPath("$.page.totalElements").value(3))
        .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(4, 5, 7)));
  }

  @Test
  void getTestCasesByRequirement_CombinedWithPriorityAndFolder_WithAnd() throws Exception {
    insertRequirementFilterData();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "EPMRPP-123492", "EPMRPP-999")
            .param("filter.in.priority", "HIGH,MEDIUM")
            .param("filter.eq.testFolderId", "4")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(4));
  }

  @Test
  void getTestCasesByRequirement_WildcardIsLiteral() throws Exception {
    insertRequirementFilterData();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "%")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
  }

  @Test
  void getTestCasesByRequirement_OnlyContainsAllowed() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.requirement", "EPMRPP-123492")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void getTestCasesByRequirement_ValueNeverSpansTwoRequirements() throws Exception {
    // TC4 has two requirements; TC5 has one requirement with a line break
    insertRequirement("REQ-F-5", "first line", 1);
    insertRequirement("REQ-F-6", "second line", 1);
    insertRequirement("REQ-F-7", "line A\nline B", 2);

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "first line\nsecond line")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));

    var rq = new SearchCriteriaRQ().addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
        .filterKey("test_case_requirement").operation(FilterOperation.CNT)
        .value("first line\nsecond line"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 4)]", empty()));

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.cnt.requirement", "LINE A\nline b")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(5));
  }

  @Test
  void getTestCasesByNegatedRequirement_NoRequirementContainsValue() throws Exception {
    // TC4 (folder 4) has two requirements; TC7 (folder 4) has none
    insertRequirement("REQ-F-5", "first line", 1);
    insertRequirement("REQ-F-6", "second line", 1);
    insertRequirement("REQ-F-7", "line A\nline B", 2);

    // No single requirement of TC4 contains the value: TC4 is kept
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.!cnt.requirement", "first line\nsecond line")
            .param("filter.eq.testFolderId", "4")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", hasItems(4, 7)));

    // A requirement of TC4 contains the value: TC4 is excluded, TC7 without requirements is kept
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.!cnt.requirement", "FIRST LINE")
            .param("filter.eq.testFolderId", "4")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[?(@.id == 4)]", empty()))
        .andExpect(jsonPath("$.content[*].id", hasItem(7)));

    // A requirement with a line break still matches its own text
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.!cnt.requirement", "LINE A\nline b")
            .param("filter.eq.testFolderId", "5")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[?(@.id == 5)]", empty()));
  }

  @Test
  void getFoldersByNegatedTestCaseRequirement_CountsMatchList() throws Exception {
    insertRequirement("REQ-F-5", "first line", 1);
    insertRequirement("REQ-F-6", "second line", 1);
    int folder4Count = folderTestCaseCount(4, null);

    assertEquals(folder4Count, folderTestCaseCount(4, "first line\nsecond line"));
    assertEquals(folder4Count - 1, folderTestCaseCount(4, "first line"));
  }

  @Test
  void getFoldersByNegatedTestCaseRequirement_EmptyFolderNotPaginated() throws Exception {
    insertRequirement("REQ-F-5", "first line", 1);
    entityManager.createNativeQuery(
            "INSERT INTO tms_test_folder (id, name, description, project_id)"
                + " SELECT 9901, 'empty requirement folder', NULL, project_id"
                + " FROM tms_test_folder WHERE id = 4")
        .executeUpdate();

    // The empty folder has the highest id: without the guard it fills the first page of size 1
    // and is then dropped by the count filter, so the page is empty.
    var rq = new SearchCriteriaRQ()
        .sort("id").order(Direction.DESC).limit(1)
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_requirement").operation(FilterOperation.NOT_CNT).value("first line"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(org.hamcrest.Matchers.not(9901)));
  }

  private int folderTestCaseCount(long folderId, String negatedRequirement) throws Exception {
    var rq = new SearchCriteriaRQ();
    if (negatedRequirement != null) {
      rq.addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
          .filterKey("test_case_requirement").operation(FilterOperation.NOT_CNT)
          .value(negatedRequirement));
    }
    var responseBody = mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    List<Integer> counts = com.jayway.jsonpath.JsonPath.read(responseBody,
        "$.items[?(@.id == " + folderId + ")].count_of_test_cases");
    assertEquals(1, counts.size());
    return counts.getFirst();
  }

  @Test
  void getFoldersByTestCaseRequirement_CountsMatchingTestCases() throws Exception {
    insertRequirementFilterData();

    var rq = new SearchCriteriaRQ().addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
        .filterKey("test_case_requirement").operation(FilterOperation.CNT).value("EPMRPP-123492"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 4)].count_of_test_cases", contains(2)))
        .andExpect(jsonPath("$.items[?(@.id == 5)]", empty()));

    var rqBoth = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_requirement").operation(FilterOperation.CNT).value("EPMRPP-123492"))
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_requirement").operation(FilterOperation.CNT).value("EPMRPP-999"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rqBoth)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 4)].count_of_test_cases", contains(2)))
        .andExpect(jsonPath("$.items[?(@.id == 5)].count_of_test_cases", contains(1)));
  }

  private MockHttpServletRequestBuilder searchTestFolders(String projectKey, SearchCriteriaRQ rq) {
    return post("/projects/" + projectKey + "/test-folders/searches")
        .contentType(APPLICATION_JSON)
        .content(mapper.writeValueAsBytes(rq));
  }

  // --- Filter by a folder and its subfolders (EPMRPP-123493) ---

  /**
   * Nests the flat fixture folders of project 1: 4 > 5 > 6. Folder 7 stays a root folder.
   * Folder 4 has 7 test cases, folder 5 has 9, folder 6 has 8.
   */
  private void nestTestCaseFolders() {
    entityManager.createNativeQuery(
            "UPDATE tms_test_folder SET parent_id = 4 WHERE id = 5;"
                + " UPDATE tms_test_folder SET parent_id = 5 WHERE id = 6;")
        .executeUpdate();
  }

  @Test
  void getTestCasesByFolderWithSubfolders_FolderAndAllSubfoldersAtAnyDepth() throws Exception {
    nestTestCaseFolders();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "4")
            .param("limit", "100")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(24))
        .andExpect(jsonPath("$.content[*].testFolder.id", everyItem(in(List.of(4, 5, 6)))))
        .andExpect(jsonPath("$.content[*].id", hasItems(4, 5, 6, 17, 45)));

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "5")
            .param("limit", "100")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(17))
        .andExpect(jsonPath("$.content[*].testFolder.id", everyItem(in(List.of(5, 6)))));
  }

  @Test
  void getTestCasesByFolderWithSubfolders_LeafFolder_SameAsTestFolderId() throws Exception {
    nestTestCaseFolders();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "6")
            .param("limit", "100")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(8))
        .andExpect(jsonPath("$.content[*].testFolder.id", everyItem(equalTo(6))));
  }

  @Test
  void getTestCasesByFolderWithSubfolders_CombinedWithPriorityAndPaging() throws Exception {
    nestTestCaseFolders();

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "4")
            .param("filter.in.priority", "HIGH")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(6))
        .andExpect(jsonPath("$.content[*].id", containsInAnyOrder(4, 10, 17, 26, 27, 34)));

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "4")
            .param("offset", "20")
            .param("limit", "10")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(24))
        .andExpect(jsonPath("$.content.length()").value(4));
  }

  @Test
  void getTestCasesByFolderWithSubfolders_FolderOfAnotherProject_Empty() throws Exception {
    // Folder 9 belongs to project 2
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "9")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(0));
  }

  @Test
  void getTestCasesByFolderWithSubfolders_OnlyEqWithANumber() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.in.testFolderIdWithSubfolders", "4,5")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.testFolderIdWithSubfolders", "abc")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void externalIdIsReturnedByCreateGetAndPatch() throws Exception {
    createTestCaseWithExternalId("Case with external id", "REQ-1::login")
        .andExpect(jsonPath("$.externalId").value("REQ-1::login"));
    var id = findByName("Case with external id").getId();
    var url = "/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case/" + id;

    mockMvc.perform(get(url).with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.externalId").value("REQ-1::login"));

    // PATCH of another field keeps the external id
    mockMvc.perform(patch(url)
            .contentType(APPLICATION_JSON)
            .content("{\"description\": \"New description\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.externalId").value("REQ-1::login"));

    mockMvc.perform(patch(url)
            .contentType(APPLICATION_JSON)
            .content("{\"externalId\": \"REQ-2::login\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.externalId").value("REQ-2::login"));
  }

  @Test
  void externalIdIsOmittedWhenNotSet() throws Exception {
    createTestCaseWithExternalId("Case without external id", null)
        .andExpect(jsonPath("$.externalId").doesNotExist());
  }

  @Test
  void getTestCasesFilteredByExternalId() throws Exception {
    createTestCaseWithExternalId("First case", "REQ-1::login");
    createTestCaseWithExternalId("Second case", "REQ-1::login, wrong password");

    for (var externalId : List.of("REQ-1::login", "REQ-1::login, wrong password")) {
      mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
              .param("filter.eq.externalId", externalId)
              .with(token(oAuthHelper.getSuperadminToken())))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.page.totalElements").value(1))
          .andExpect(jsonPath("$.content[0].externalId").value(externalId));
    }

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .param("filter.eq.externalId", "REQ-1")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(0));
  }

  private ResultActions createTestCaseWithExternalId(String name, String externalId)
      throws Exception {
    var request = new TmsTestCaseRQ();
    request.setName(name);
    request.setTestFolderId(3L);
    request.setExternalId(externalId);
    return mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/test-case")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  private TmsTestCase findByName(String name) {
    return testCaseRepository.findAll().stream()
        .filter(testCase -> name.equals(testCase.getName()))
        .findFirst()
        .orElseThrow();
  }
}
