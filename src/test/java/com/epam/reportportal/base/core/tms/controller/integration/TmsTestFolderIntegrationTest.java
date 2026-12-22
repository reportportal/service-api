package com.epam.reportportal.base.core.tms.controller.integration;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderExportFileType;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualScenarioType;
import com.epam.reportportal.base.core.tms.dto.TmsRequirementRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTextManualScenarioRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestFolderRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlanTestCaseId;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Integration tests for TmsTestFolderController. Tests the full flow of test folder operations including database
 * interactions.
 */
@Sql("/db/tms/tms-test-folder/tms-test-folder-fill.sql")
@ExtendWith(MockitoExtension.class)
class TmsTestFolderIntegrationTest extends BaseMvcTest {

  private static final String SUPERADMIN_PROJECT_KEY = "superadmin_personal";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private TmsTestFolderRepository tmsTestFolderRepository;

  @Autowired
  private TmsTestCaseRepository tmsTestCaseRepository;

  @Autowired
  private TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private JsonMapper objectMapper;

  @Test
  void createRootTestFolderIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("description_create")
        .name("name_create")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.index").exists());

    // Find the created folder (assuming it gets ID based on sequence or max+1)
    var createdFolder = tmsTestFolderRepository.findAll().stream()
        .filter(f -> f.getName().equals("name_create"))
        .findFirst();

    assertTrue(createdFolder.isPresent());
    assertEquals(request.getName(), createdFolder.get().getName());
    assertEquals(request.getDescription(), createdFolder.get().getDescription());
    assertEquals(1L, createdFolder.get().getProject().getId());
    assertNull(createdFolder.get().getParentTestFolder());
  }

  @Test
  void createTestFolderWithExistingParentIdIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder description")
        .name("Child folder")
        .parentTestFolderId(3L) // Use existing folder by ID
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.parentFolderId").value(3L));

    // Verify in database
    var createdFolder = tmsTestFolderRepository.findAll().stream()
        .filter(f -> f.getName().equals("Child folder"))
        .findFirst();

    assertTrue(createdFolder.isPresent());
    assertNotNull(createdFolder.get().getParentTestFolder());
    assertEquals(3L, createdFolder.get().getParentTestFolder().getId());
  }

  @Test
  void createTestFolderWithNewRootParentFolderIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder with new parent")
        .name("Child folder with new parent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Root Parent Folder")
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.parentFolderId").exists());

    entityManager.clear();

    // Verify both folders are created
    var createdChildFolder = tmsTestFolderRepository.findAll().stream()
        .filter(f -> f.getName().equals("Child folder with new parent"))
        .findFirst();

    assertTrue(createdChildFolder.isPresent());
    assertNotNull(createdChildFolder.get().getParentTestFolder());
    assertEquals("New Root Parent Folder",
        createdChildFolder.get().getParentTestFolder().getName());
    assertNull(createdChildFolder.get().getParentTestFolder()
        .getParentTestFolder()); // New parent has no parent
  }

  @Test
  void createTestFolderWithNestedNewParentFolderIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder with nested new parent")
        .name("Child folder with nested parent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent Folder with Grandparent")
            .parentTestFolderId(3L) // New parent will have existing folder 3 as parent
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.parentFolderId").exists());

    // Verify hierarchy is created correctly
    var createdChildFolder = tmsTestFolderRepository.findAll().stream()
        .filter(f -> f.getName().equals("Child folder with nested parent"))
        .findFirst();

    assertTrue(createdChildFolder.isPresent());
    assertNotNull(createdChildFolder.get().getParentTestFolder());
    assertEquals("New Parent Folder with Grandparent",
        createdChildFolder.get().getParentTestFolder().getName());
    assertNotNull(createdChildFolder.get().getParentTestFolder().getParentTestFolder());
    assertEquals(3L, createdChildFolder.get().getParentTestFolder().getParentTestFolder().getId());
  }

  @Test
  void createTestFolderWithNonExistentParentIdIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder with invalid parent")
        .name("Child folder invalid parent")
        .parentTestFolderId(999L) // Non-existent folder ID
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void createTestFolderWithNewParentHavingNonExistentGrandparentIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder with invalid grandparent")
        .name("Child folder invalid grandparent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent with Invalid Grandparent")
            .parentTestFolderId(999L) // Non-existent grandparent folder ID
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void createTestFolderWithBothParentOptionsValidationIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Child folder with both parent options")
        .name("Child folder both options")
        .parentTestFolderId(3L)
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent Folder")
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(
            containsString("Either parent folder id or parent folder name should be set")));
  }

  @Test
  void updateTestFolderIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("description_updated")
        .name("name_updated")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/3")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()));

    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(3L);
    assertTrue(folder.isPresent());
    assertEquals(request.getName(), folder.get().getName());
    assertEquals(request.getDescription(), folder.get().getDescription());
    assertEquals(1L, folder.get().getProject().getId());
  }

  @Test
  void updateTestFolderWithNewParentIdIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Updated description with new parent")
        .name("Updated name with new parent")
        .parentTestFolderId(4L)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/3")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.parentFolderId").value(4L));

    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(3L);
    assertTrue(folder.isPresent());
    assertEquals(request.getName(), folder.get().getName());
    assertEquals(request.getDescription(), folder.get().getDescription());
    assertNotNull(folder.get().getParentTestFolder());
    assertEquals(4L, folder.get().getParentTestFolder().getId());
  }

  @Test
  void updateTestFolderWithNewParentFolderIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .description("Updated description with brand new parent")
        .name("Updated name with brand new parent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("Brand New Parent for Update")
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(put("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/3")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(request.getName()))
        .andExpect(jsonPath("$.description").value(request.getDescription()))
        .andExpect(jsonPath("$.parentFolderId").exists());
  }

  @Test
  void patchTestFolderIntegrationTest() throws Exception {
    Optional<TmsTestFolder> originalFolder = tmsTestFolderRepository.findById(4L);
    assertTrue(originalFolder.isPresent());

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("patched_name")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/4")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("patched_name"));

    Optional<TmsTestFolder> updatedFolder = tmsTestFolderRepository.findById(4L);
    assertTrue(updatedFolder.isPresent());
    assertEquals("patched_name", updatedFolder.get().getName());
    assertEquals(originalFolder.get().getDescription(), updatedFolder.get().getDescription());
  }

  @Test
  void patchTestFolderWithNewParentIdIntegrationTest() throws Exception {
    Optional<TmsTestFolder> originalFolder = tmsTestFolderRepository.findById(4L);
    assertTrue(originalFolder.isPresent());

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .parentTestFolderId(5L)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/4")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.parentFolderId").value(5L));

    Optional<TmsTestFolder> updatedFolder = tmsTestFolderRepository.findById(4L);
    assertTrue(updatedFolder.isPresent());
    assertEquals(originalFolder.get().getName(), updatedFolder.get().getName());
    assertEquals(originalFolder.get().getDescription(), updatedFolder.get().getDescription());
    assertNotNull(updatedFolder.get().getParentTestFolder());
    assertEquals(5L, updatedFolder.get().getParentTestFolder().getId());
  }

  @Test
  void patchTestFolderNotFoundIntegrationTest() throws Exception {
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("patched_name")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/999")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void getTestFolderByIdIntegrationTest() throws Exception {
    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(4L);
    assertTrue(folder.isPresent());

    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/4")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(folder.get().getId()))
        .andExpect(jsonPath("$.name").value(folder.get().getName()))
        .andExpect(jsonPath("$.description").value(folder.get().getDescription()))
        .andExpect(jsonPath("$.countOfTestCases").exists());
  }

  @Test
  void getTestFolderByIdNotFoundIntegrationTest() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/999")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void getFoldersByCriteriaWithoutTestPlanIdIntegrationTest() throws Exception {
    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(5L);
    assertTrue(folder.isPresent());

    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, new SearchCriteriaRQ())
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items[?(@.id == %d)]", folder.get().getId()).exists())
        .andExpect(jsonPath("$.items[?(@.id == %d)].name", folder.get().getId()).value(
            folder.get().getName()))
        .andExpect(jsonPath("$.items[?(@.id == %d)].description", folder.get().getId()).value(
            folder.get().getDescription()));
  }

  @Test
  void getFoldersByCriteriaWithTestPlanIdIntegrationTest() throws Exception {
    // Test plan 4: TC 100,101→folder 3; 103→6; 109→4; 112→5; 115→19; 116→20
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.EQ)
            .value("4"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.total_count").value(6))
        .andExpect(jsonPath("$.items[?(@.id == 3)].count_of_test_cases").value(2))
        .andExpect(jsonPath("$.items[?(@.id == 4)].count_of_test_cases").value(1))
        .andExpect(jsonPath("$.items[?(@.id == 5)].count_of_test_cases").value(1))
        .andExpect(jsonPath("$.items[?(@.id == 6)].count_of_test_cases").value(1))
        .andExpect(jsonPath("$.items[?(@.id == 19)].count_of_test_cases").value(1))
        .andExpect(jsonPath("$.items[?(@.id == 20)].count_of_test_cases").value(1));
  }

  @Test
  void getFoldersByCriteriaWithNonExistentTestPlanIdIntegrationTest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.EQ)
            .value("999"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void getFoldersByCriteriaWithForeignProjectIdFilterReturnsEmptyPage() throws Exception {
    // Project 2 has a folder: a project_id criterion must not replace the project of the path
    entityManager.createNativeQuery(
        "INSERT INTO tms_test_folder (id, project_id, \"name\", \"index\") "
            + "VALUES (900, 2, 'foreign_folder', 0)").executeUpdate();

    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("project_id")
            .operation(FilterOperation.EQ)
            .value("2"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0))
        .andExpect(jsonPath("$.total_count").value(0));
  }

  @Test
  void getFoldersByCriteriaWithForeignTestPlanIdReturnsNothing() throws Exception {
    entityManager.createNativeQuery(
        "INSERT INTO tms_test_plan (id, \"name\", project_id, display_id) "
            + "VALUES (900, 'foreign_plan', 2, 'TP-900')").executeUpdate();
    // A test case of this project linked into the foreign plan (polluted membership)
    entityManager.createNativeQuery(
        "INSERT INTO tms_test_plan_test_case (test_plan_id, test_case_id) VALUES (900, 100)")
        .executeUpdate();

    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.EQ)
            .value("900"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void getFoldersByCriteriaWithNotEqualsTestPlanIdReturnsFoldersWithoutCasesOfThatPlan()
      throws Exception {
    // Plan 4 has cases in folders 3, 4, 5, 6, 19 and 20; the other 14 of the 20 folders have
    // cases of other plans only (7, 8, 9, 21) or no cases at all (10-18, 22)
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.NE)
            .value("4"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total_count").value(14))
        .andExpect(jsonPath("$.items[?(@.id == 22)]").isNotEmpty())
        .andExpect(jsonPath("$.items[?(@.id == 12)]").isNotEmpty())
        .andExpect(jsonPath("$.items[?(@.id == 7)]").isNotEmpty())
        .andExpect(jsonPath("$.items[?(@.id == 5)]").isEmpty())
        .andExpect(jsonPath("$.items[?(@.id == 20)]").isEmpty());
  }

  @Test
  void getFoldersByCriteriaWithNotEqualsForeignTestPlanIdReturnsAllFolders() throws Exception {
    entityManager.createNativeQuery(
        "INSERT INTO tms_test_plan (id, \"name\", project_id, display_id) "
            + "VALUES (900, 'foreign_plan', 2, 'TP-900')").executeUpdate();

    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.NE)
            .value("900"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total_count").value(20))
        .andExpect(jsonPath("$.items[?(@.id == 22)]").isNotEmpty())
        .andExpect(jsonPath("$.items[?(@.id == 3)]").isNotEmpty());
  }

  @Test
  void getFoldersByCriteriaWithInvalidTestPlanIdIntegrationTest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_plan_id")
            .operation(FilterOperation.EQ)
            .value("invalid"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void testDeleteTestFolder() throws Exception {
    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(5L);
    assertTrue(folder.isPresent());

    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/5")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    boolean exists = tmsTestFolderRepository.existsById(5L);
    assertFalse(exists);
  }

  @Test
  void deleteTestFolderWithSubfoldersAndTestCasesInTestPlanIntegrationTest() throws Exception {
    long folderId = 3L;
    long projectId = 1L;

    Optional<TmsTestFolder> folder = tmsTestFolderRepository.findById(folderId);
    assertTrue(folder.isPresent());

    List<Long> folderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, folderId);
    assertTrue(folderIds.size() > 1, "Folder hierarchy must contain subfolders");

    List<Long> testCaseIds = tmsTestCaseRepository.findIdsByProjectIdAndTestFolderId(projectId, folderId);
    assertFalse(testCaseIds.isEmpty(), "Folder hierarchy must contain test cases");

    // Precondition: ensure at least one descendant test case in the folder hierarchy is associated with a test plan
    Long targetTestCaseId = testCaseIds.get(testCaseIds.size() - 1);
    Long testPlanId = 4L;
    tmsTestPlanTestCaseRepository.insertTestPlanTestCaseIgnoreConflict(testPlanId, targetTestCaseId);

    var associationId = new TmsTestPlanTestCaseId(testPlanId, targetTestCaseId);
    assertTrue(tmsTestPlanTestCaseRepository.existsById(associationId),
        "Precondition failed: test case must be linked to a test plan before deletion");

    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/" + folderId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    boolean exists = tmsTestFolderRepository.existsById(folderId);
    assertFalse(exists);
    assertFalse(tmsTestPlanTestCaseRepository.existsById(associationId),
        "Test plan-test case association must be deleted when folder is deleted");
  }

  @Test
  void deleteNonExistentTestFolderIntegrationTest() throws Exception {
    mockMvc
        .perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/999")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound()); // Delete is idempotent in this implementation
  }

  @Test
  void testExportFolderToCsv() throws Exception {
    // Arrange
    long folderId = 3L;
    var fileType = TmsTestFolderExportFileType.CSV;

    // Verify folder exists before export
    var folder = tmsTestFolderRepository.findById(folderId);
    assertTrue(folder.isPresent());

    // Act & Assert
    var result = mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/export/{fileType}",
                folderId, fileType)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
        .andExpect(header().string("Content-Disposition",
            String.format("attachment; filename=\"test_folder_%d_export.csv\"", folderId)))
        .andReturn();

    // Additional verification for CSV content
    var content = result.getResponse().getContentAsString();
    assertTrue(content.contains("Id,Name,Description,Level,Path,Parent Id"));
    assertTrue(content.contains(String.valueOf(folderId)));
    assertTrue(content.contains(folder.get().getName()));
  }

  @Test
  void findAllFolderIdsInHierarchy_TerminatesOnCycleAndSkipsOtherProjects() {
    // 3 -> 6 -> 8 and 8 -> 3 closes a cycle; folder 901 of project 2 hangs under 3
    entityManager.createNativeQuery("UPDATE tms_test_folder SET parent_id = 8 WHERE id = 3")
        .executeUpdate();
    entityManager.createNativeQuery(
        "INSERT INTO tms_test_folder (id, project_id, \"name\", \"index\", parent_id) "
            + "VALUES (901, 2, 'foreign_child', 0, 3)").executeUpdate();

    var ids = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L, 3L);

    assertEquals(ids.size(), ids.stream().distinct().count());
    assertTrue(ids.containsAll(List.of(3L, 6L, 7L, 8L)));
    assertFalse(ids.contains(901L));
  }

  @Test
  void exportFolderToCsv_WithParentCycle_ExportsEachFolderOnce() throws Exception {
    entityManager.createNativeQuery("UPDATE tms_test_folder SET parent_id = 8 WHERE id = 3")
        .executeUpdate();
    entityManager.clear();

    var content = mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/export/{fileType}",
                3L, TmsTestFolderExportFileType.CSV)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals(1, content.lines().filter(line -> line.startsWith("3,")).count());
    assertEquals(1, content.lines().filter(line -> line.startsWith("8,")).count());
  }

  @Test
  void testExportFolderToCsvWithHierarchy() throws Exception {
    // This test assumes folder 3 has subfolders
    long folderId = 3L;
    var fileType = TmsTestFolderExportFileType.CSV;

    // Verify folder exists before export
    var folder = tmsTestFolderRepository.findById(folderId);
    assertTrue(folder.isPresent());

    // Act & Assert
    var result = mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/export/{fileType}",
                folderId, fileType)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    // Verify that the CSV contains multiple lines (header + at least one data row)
    var content = result.getResponse().getContentAsString();
    var lines = content.split("\n");
    assertTrue(lines.length > 1, "Export should contain at least header and one data row");
  }

  @Test
  void testExportNonExistingFolderToCsv() throws Exception {
    // Arrange
    long nonExistentFolderId = 999L;
    var fileType = TmsTestFolderExportFileType.CSV;

    // Verify folder doesn't exist
    var folder = tmsTestFolderRepository.findById(nonExistentFolderId);
    assertFalse(folder.isPresent());

    // Act & Assert - should return 404 Not Found
    mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/export/{fileType}",
                nonExistentFolderId, fileType)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }


  @Test
  void duplicateTestFolder_RootFolder_Success() throws Exception {
    // Arrange
    Long sourceFolderId = 3L;
    Optional<TmsTestFolder> sourceFolder = tmsTestFolderRepository.findById(sourceFolderId);
    assertTrue(sourceFolder.isPresent());

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated Folder"))
        .andExpect(jsonPath("$.folderDuplicationStatistic").exists())
        .andExpect(jsonPath("$.folderDuplicationStatistic.totalCount").exists())
        .andExpect(jsonPath("$.folderDuplicationStatistic.successCount").exists())
        .andExpect(jsonPath("$.testCaseDuplicationStatistic").exists())
        .andExpect(jsonPath("$.testCaseDuplicationStatistic.totalCount").exists())
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify duplicated folder exists in database
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertEquals("Duplicated Folder", duplicatedFolder.get().getName());
    assertNotEquals(sourceFolderId, duplicatedFolder.get().getId());

    // Assert - verify statistics
    assertNotNull(response.getFolderDuplicationStatistic());
    assertTrue(response.getFolderDuplicationStatistic().getSuccessCount() > 0);
    assertEquals(0, response.getFolderDuplicationStatistic().getFailureCount());
  }

  @Test
  void duplicateFolder_WithTestCaseHavingRequirements_CopiesRequirementsWithNewIds()
      throws Exception {
    var originalId = createTextTestCaseWithTwoRequirements(9L);
    var originalRequirements = findRequirementsOfTestCase(originalId);

    var request = TmsTestFolderRQ.builder().name("Folder copy with requirements").build();
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate", 9L)
                .contentType("application/json")
                .content(requirementsMapper.writeValueAsString(request))
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    var folderCopyId = requirementsMapper.readValue(result.getResponse().getContentAsString(),
        DuplicateTmsTestFolderRS.class).getId();

    entityManager.flush();
    var copiedTestCaseIds = entityManager.createNativeQuery(
            "SELECT id FROM tms_test_case WHERE test_folder_id = :folderId AND name = "
                + "(SELECT name FROM tms_test_case WHERE id = :originalId)")
        .setParameter("folderId", folderCopyId)
        .setParameter("originalId", originalId)
        .getResultList();
    assertEquals(1, copiedTestCaseIds.size());
    var copyId = ((Number) copiedTestCaseIds.getFirst()).longValue();

    assertRequirementsCopied(originalRequirements, findRequirementsOfTestCase(copyId));
    var originalAfter = findRequirementsOfTestCase(originalId);
    assertEquals(originalRequirements.get(0)[0], originalAfter.get(0)[0]);
    assertEquals(originalRequirements.get(1)[0], originalAfter.get(1)[0]);
  }

  @Test
  void duplicateTestFolder_WithExistingParentId_Success() throws Exception {
    // Arrange
    Long sourceFolderId = 4L;
    Long targetParentId = 3L;

    Optional<TmsTestFolder> sourceFolder = tmsTestFolderRepository.findById(sourceFolderId);
    assertTrue(sourceFolder.isPresent());

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Into Existing Parent")
        .parentTestFolderId(targetParentId)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated Into Existing Parent"))
        .andExpect(jsonPath("$.parentFolderId").value(targetParentId))
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify duplicated folder has correct parent
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertNotNull(duplicatedFolder.get().getParentTestFolder());
    assertEquals(targetParentId, duplicatedFolder.get().getParentTestFolder().getId());
  }

  @Test
  void duplicateTestFolder_WithNewParentFolder_Success() throws Exception {
    // Arrange
    var sourceFolderId = 4L;

    var request = TmsTestFolderRQ
        .builder()
        .name("Duplicated With New Parent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("Brand New Parent Folder")
            .build())
        .build();
    var mapper = JsonMapper.builder().build();
    var jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated With New Parent"))
        .andExpect(jsonPath("$.parentFolderId").exists())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify duplicated folder has correct parent
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertNotNull(duplicatedFolder.get().getParentTestFolder());
    assertEquals("Brand New Parent Folder", duplicatedFolder.get().getParentTestFolder().getName());
  }

  @Test
  void duplicateTestFolder_WithNewNestedParentFolder_Success() throws Exception {
    // Arrange
    Long sourceFolderId = 4L;
    Long grandparentId = 3L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated With Nested Parent")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Nested Parent")
            .parentTestFolderId(grandparentId)
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated With Nested Parent"))
        .andExpect(jsonPath("$.parentFolderId").exists())
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify hierarchy
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertNotNull(duplicatedFolder.get().getParentTestFolder());
    assertEquals("New Nested Parent", duplicatedFolder.get().getParentTestFolder().getName());
    assertNotNull(duplicatedFolder.get().getParentTestFolder().getParentTestFolder());
    assertEquals(grandparentId,
        duplicatedFolder.get().getParentTestFolder().getParentTestFolder().getId());
  }

  @Test
  void duplicateTestFolder_WithSubfolders_DuplicatesHierarchy() throws Exception {
    // Arrange - folder 3 should have subfolders in test data
    Long sourceFolderId = 3L;
    Optional<TmsTestFolder> sourceFolder = tmsTestFolderRepository.findById(sourceFolderId);
    assertTrue(sourceFolder.isPresent());

    // Get count of subfolders before duplication
    List<Long> allFolderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L,
        sourceFolderId);
    int expectedFolderCount = allFolderIds.size();

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Hierarchy")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated Hierarchy"))
        .andExpect(jsonPath("$.folderDuplicationStatistic.totalCount").value(expectedFolderCount))
        .andExpect(jsonPath("$.folderDuplicationStatistic.successCount").value(expectedFolderCount))
        .andExpect(jsonPath("$.folderDuplicationStatistic.failureCount").value(0))
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify all folders in hierarchy are duplicated
    List<Long> duplicatedHierarchyIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L,
        response.getId());
    assertEquals(expectedFolderCount, duplicatedHierarchyIds.size());

    // Assert - verify duplicated root folder
    Optional<TmsTestFolder> duplicatedRoot = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedRoot.isPresent());
    assertEquals("Duplicated Hierarchy", duplicatedRoot.get().getName());
  }

  @Test
  void duplicateTestFolder_WithTestCases_DuplicatesTestCases() throws Exception {
    // Arrange - use folder that has test cases
    Long sourceFolderId = 3L;
    Optional<TmsTestFolder> sourceFolder = tmsTestFolderRepository.findById(sourceFolderId);
    assertTrue(sourceFolder.isPresent());

    // Get test cases count in source folder hierarchy
    List<Long> sourceFolderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L,
        sourceFolderId);
    long originalTestCaseCount = tmsTestCaseRepository.findAll().stream()
        .filter(tc -> sourceFolderIds.contains(tc.getTestFolder().getId()))
        .count();

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated With Test Cases")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Duplicated With Test Cases"))
        .andExpect(jsonPath("$.testCaseDuplicationStatistic").exists())
        .andExpect(jsonPath("$.testCaseDuplicationStatistic.totalCount").value(
            greaterThanOrEqualTo(0)))
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify test cases are duplicated
    if (originalTestCaseCount > 0) {
      assertTrue(response.getTestCaseDuplicationStatistic().getSuccessCount() > 0);
      assertEquals(originalTestCaseCount,
          response.getTestCaseDuplicationStatistic().getTotalCount().longValue());
    }
  }

  @Test
  void duplicateTestFolder_WithNameConflict_GeneratesUniqueName() throws Exception {
    // Arrange
    Long sourceFolderId = 3L;

    // First duplication
    TmsTestFolderRQ request1 = TmsTestFolderRQ.builder()
        .name("Duplicate Name Test")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent1 = mapper.writeValueAsString(request1);

    var result1 = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent1)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Duplicate Name Test"))
        .andReturn();

    // Second duplication with same name
    TmsTestFolderRQ request2 = TmsTestFolderRQ.builder()
        .name("Duplicate Name Test")
        .build();
    String jsonContent2 = mapper.writeValueAsString(request2);

    var result2 = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent2)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Duplicate Name Test-1"))
        .andExpect(jsonPath("$.subFolders").doesNotExist())
        .andReturn();

    // Parse responses
    var responseContent1 = result1.getResponse().getContentAsString();
    var responseContent2 = result2.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response1 = mapper.readValue(responseContent1,
        DuplicateTmsTestFolderRS.class);
    DuplicateTmsTestFolderRS response2 = mapper.readValue(responseContent2,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify both folders exist with different IDs and names
    assertNotEquals(response1.getId(), response2.getId());
    assertEquals("Duplicate Name Test", response1.getName());
    assertEquals("Duplicate Name Test-1", response2.getName());
  }

  @Test
  void duplicateTestFolder_NonExistentSourceFolder_ReturnsNotFound() throws Exception {
    // Arrange
    Long nonExistentFolderId = 999L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Should Not Be Created")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act & Assert
    mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                nonExistentFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void duplicateTestFolder_WithNonExistentParentId_ReturnsNotFound() throws Exception {
    // Arrange
    Long sourceFolderId = 3L;
    Long nonExistentParentId = 999L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(nonExistentParentId)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act & Assert
    mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void duplicateTestFolder_WithBothParentOptions_ReturnsBadRequest() throws Exception {
    // Arrange
    Long sourceFolderId = 3L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(4L)
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent")
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act & Assert
    mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(
            "Either parent folder id or parent folder name should be set")));
  }

  @Test
  void duplicateTestFolder_MultipleTimesWithIncrement_Success() throws Exception {
    // Arrange
    Long sourceFolderId = 3L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Multi Duplicate Test")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act - First duplication
    var result1 = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Multi Duplicate Test"))
        .andReturn();

    // Act - Second duplication
    var result2 = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Multi Duplicate Test-1"))
        .andReturn();

    // Act - Third duplication
    var result3 = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Multi Duplicate Test-2"))
        .andReturn();

    // Parse responses
    var responseContent1 = result1.getResponse().getContentAsString();
    var responseContent2 = result2.getResponse().getContentAsString();
    var responseContent3 = result3.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response1 = mapper.readValue(responseContent1,
        DuplicateTmsTestFolderRS.class);
    DuplicateTmsTestFolderRS response2 = mapper.readValue(responseContent2,
        DuplicateTmsTestFolderRS.class);
    DuplicateTmsTestFolderRS response3 = mapper.readValue(responseContent3,
        DuplicateTmsTestFolderRS.class);

    // Assert - all three folders have unique IDs and names
    assertNotEquals(response1.getId(), response2.getId());
    assertNotEquals(response2.getId(), response3.getId());
    assertNotEquals(response1.getId(), response3.getId());

    assertEquals("Multi Duplicate Test", response1.getName());
    assertEquals("Multi Duplicate Test-1", response2.getName());
    assertEquals("Multi Duplicate Test-2", response3.getName());
  }

  @Test
  void duplicateTestFolder_ComplexHierarchyWithTestCases_Success() throws Exception {
    // Arrange - folder 3 should have complex hierarchy with subfolders and test cases
    Long sourceFolderId = 3L;

    // Get source folder structure
    List<Long> sourceFolderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L,
        sourceFolderId);
    int expectedFolderCount = sourceFolderIds.size();

    // Get test cases count
    long originalTestCaseCount = tmsTestCaseRepository.findAll().stream()
        .filter(tc -> sourceFolderIds.contains(tc.getTestFolder().getId()))
        .count();

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Complex Hierarchy Duplicate")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Complex Hierarchy Duplicate"))
        .andExpect(jsonPath("$.folderDuplicationStatistic").exists())
        .andExpect(jsonPath("$.folderDuplicationStatistic.totalCount").value(expectedFolderCount))
        .andExpect(jsonPath("$.testCaseDuplicationStatistic").exists())
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify folder hierarchy
    List<Long> duplicatedFolderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L,
        response.getId());
    assertEquals(expectedFolderCount, duplicatedFolderIds.size());

    // Assert - verify test cases are duplicated and in correct folders
    if (originalTestCaseCount > 0) {

      // Verify total test case count increased
      long totalTestCaseCount = tmsTestCaseRepository.count();
      assertTrue(totalTestCaseCount >= originalTestCaseCount * 2);
    }

    // Assert - verify statistics
    assertEquals(expectedFolderCount,
        response.getFolderDuplicationStatistic().getTotalCount().intValue());
    assertEquals(0, response.getFolderDuplicationStatistic().getFailureCount());
    assertTrue(response.getFolderDuplicationStatistic().getSuccessCount() > 0);
  }

  @Test
  void duplicateTestFolder_EmptyFolder_Success() throws Exception {
    // Arrange - create empty folder first
    TmsTestFolderRQ createRequest = TmsTestFolderRQ.builder()
        .name("Empty Folder For Duplication")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String createJsonContent = mapper.writeValueAsString(createRequest);

    var createResult = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .contentType("application/json")
            .content(createJsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    var createResponseContent = createResult.getResponse().getContentAsString();
    TmsTestFolderRS createdFolder = mapper.readValue(createResponseContent, TmsTestFolderRS.class);
    Long createdFolderId = createdFolder.getId();

    // Act - Duplicate empty folder
    TmsTestFolderRQ duplicateRequest = TmsTestFolderRQ.builder()
        .name("Duplicated Empty Folder")
        .build();
    String duplicateJsonContent = mapper.writeValueAsString(duplicateRequest);

    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                createdFolderId)
                .contentType("application/json")
                .content(duplicateJsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Duplicated Empty Folder"))
        .andExpect(jsonPath("$.countOfTestCases").value(0))
        .andExpect(jsonPath("$.folderDuplicationStatistic.totalCount").value(1))
        .andExpect(jsonPath("$.folderDuplicationStatistic.successCount").value(1))
        .andExpect(jsonPath("$.testCaseDuplicationStatistic.totalCount").value(0))
        .andExpect(jsonPath("$.testCaseDuplicationStatistic.successCount").value(0))
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertEquals("Duplicated Empty Folder", duplicatedFolder.get().getName());
    assertEquals(0L, response.getCountOfTestCases());
  }

  @Test
  void duplicateTestFolder_SubfolderIntoParent_Success() throws Exception {
    // Arrange - duplicate subfolder and place it into a different parent
    Long sourceFolderId = 4L; // Assuming this is a subfolder
    Long newParentId = 5L;

    Optional<TmsTestFolder> sourceFolder = tmsTestFolderRepository.findById(sourceFolderId);
    assertTrue(sourceFolder.isPresent());

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Moved Subfolder Duplicate")
        .parentTestFolderId(newParentId)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Moved Subfolder Duplicate"))
        .andExpect(jsonPath("$.parentFolderId").value(newParentId))
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - verify folder is in new parent
    Optional<TmsTestFolder> duplicatedFolder = tmsTestFolderRepository.findById(response.getId());
    assertTrue(duplicatedFolder.isPresent());
    assertNotNull(duplicatedFolder.get().getParentTestFolder());
    assertEquals(newParentId, duplicatedFolder.get().getParentTestFolder().getId());
  }

  @Test
  void duplicateTestFolder_WithNewParentFolderHavingInvalidGrandparent_ReturnsNotFound()
      throws Exception {
    // Arrange
    Long sourceFolderId = 3L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent")
            .parentTestFolderId(999L) // Non-existent grandparent
            .build())
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act & Assert
    mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound())
        .andExpect(content().string(containsString("Test Folder with id: 999")));
  }

  @Test
  void duplicateTestFolder_VerifySubfoldersHaveCorrectNames() throws Exception {
    // Arrange - folder 3 should have subfolders
    Long sourceFolderId = 3L;

    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .name("Root Duplicate For Name Test")
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    // Act
    var result = mockMvc.perform(
            post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/{folderId}/duplicate",
                sourceFolderId)
                .contentType("application/json")
                .content(jsonContent)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Root Duplicate For Name Test"))
        .andReturn();

    // Parse response
    var responseContent = result.getResponse().getContentAsString();
    DuplicateTmsTestFolderRS response = mapper.readValue(responseContent,
        DuplicateTmsTestFolderRS.class);

    // Assert - the copy has the same subfolder tree with the same names as the source
    var duplicatedSubfolderPaths = findSubfolderPathsInHierarchy(response.getId());
    var sourceSubfolderPaths = findSubfolderPathsInHierarchy(sourceFolderId);

    assertFalse(sourceSubfolderPaths.isEmpty());
    assertEquals(sourceSubfolderPaths, duplicatedSubfolderPaths);
  }

  /**
   * Returns the path of each subfolder relative to the root folder (e.g. "Sub/Nested"), sorted.
   */
  private List<String> findSubfolderPathsInHierarchy(Long rootFolderId) {
    var folderIds = tmsTestFolderRepository.findAllFolderIdsInHierarchy(1L, rootFolderId);
    var foldersById = tmsTestFolderRepository.findAllById(folderIds).stream()
        .collect(Collectors.toMap(TmsTestFolder::getId, Function.identity()));

    return foldersById.values().stream()
        .filter(f -> !f.getId().equals(rootFolderId))
        .map(f -> pathFromRoot(f, rootFolderId, foldersById))
        .sorted()
        .toList();
  }

  private String pathFromRoot(TmsTestFolder folder, Long rootFolderId,
      Map<Long, TmsTestFolder> foldersById) {
    var names = new ArrayDeque<String>();
    var current = folder;
    while (!current.getId().equals(rootFolderId)) {
      names.addFirst(current.getName());
      current = foldersById.get(current.getParentTestFolder().getId());
    }
    return String.join("/", names);
  }

  @Test
  void patchTestFolderMoveToRootIntegrationTest() throws Exception {
    // Given - folder 4 initially has parent folder 1 (Smoke Tests - Login is subfolder of Smoke Tests)
    var originalFolder = tmsTestFolderRepository.findById(22L);
    assertTrue(originalFolder.isPresent());
    assertNotNull(originalFolder.get().getParentTestFolder());
    assertEquals(3L, originalFolder.get().getParentTestFolder().getId());

    // Create request with empty parentTestFolder object to move to root
    var request = TmsTestFolderRQ.builder()
        .parentTestFolder(NewTestFolderRQ.builder().build()) // Empty object {} means move to root
        .build();
    var mapper = JsonMapper.builder().build();
    var jsonContent = mapper.writeValueAsString(request);

    // When - patch folder to move it to root level
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/22")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(22L))
        .andExpect(jsonPath("$.parentFolderId").doesNotExist()); // No parent folder ID
  }

  @Test
  void reorderTestFoldersIntegrationTest() throws Exception {
    // Initial state check: folders 6, 7, 10, 11 under parent 3
    // Assume indexes are 0, 1, 2, 3 respectively (from SQL data)

    // Move folder 10 (index 2) to index 0
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .index(0)
        .parentTestFolderId(3L) // Keep same parent
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/10")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.index").value(0));
  }

  @Test
  void moveFolderToNewParentWithIndexUpdateIntegrationTest() throws Exception {
    // Initial state: Folder 8 (child of 6) has index 0.
    // Parent 3 has children 6 (0), 7 (1), 10 (2), 11 (3).

    // Move folder 8 to parent 3 at index 1
    TmsTestFolderRQ request = TmsTestFolderRQ.builder()
        .parentTestFolderId(3L)
        .index(1)
        .build();
    JsonMapper mapper = JsonMapper.builder().build();
    String jsonContent = mapper.writeValueAsString(request);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder/8")
            .contentType("application/json")
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.index").value(1))
        .andExpect(jsonPath("$.parentFolderId").value(3L));
  }

  @Test
  void getFoldersByTestCaseNameFilterIntegrationTest() throws Exception {
    // Filter by test case name "TC100" which is in folder 3
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_name")
            .operation(FilterOperation.CNT)
            .value("TC100"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(3));
  }

  @Test
  void getFoldersByTestCasePriorityFilterIntegrationTest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .sort("id")
        .order(Direction.ASC)
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_priority")
            .operation(FilterOperation.EQ)
            .value("HIGH"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(8))
        .andExpect(jsonPath("$.items[0].id").value(3))
        .andExpect(jsonPath("$.items[1].id").value(4))
        .andExpect(jsonPath("$.items[2].id").value(5))
        .andExpect(jsonPath("$.items[3].id").value(6))
        .andExpect(jsonPath("$.items[4].id").value(7))
        .andExpect(jsonPath("$.items[5].id").value(8))
        .andExpect(jsonPath("$.items[6].id").value(19))
        .andExpect(jsonPath("$.items[7].id").value(20));
  }

  @Test
  void getFoldersByTestCaseNameAndPriorityFilterIntegrationTest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .sort("id").order(Direction.ASC)
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_name")
            .operation(FilterOperation.CNT)
            .value("TC1"))
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_priority")
            .operation(FilterOperation.EQ)
            .value("MEDIUM"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(8));
  }

  @Test
  void getFoldersByNonExistentTestCaseNameFilterIntegrationTest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_name")
            .operation(FilterOperation.CNT)
            .value("NonExistentTC"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void verifyCountOfTestCasesWithFilter() throws Exception {
    // Folder 3 has 3 test cases: TC100(HIGH), TC101(MEDIUM), TC102(LOW)
    // Filter by priority HIGH -> count should be 1 (only TC100)

    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("id")
            .operation(FilterOperation.EQ)
            .value("3"))
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_priority")
            .operation(FilterOperation.EQ)
            .value("HIGH"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items[0].id").value(3))
        .andExpect(jsonPath("$.items[0].count_of_test_cases").value(1));
  }

  @Test
  void searchFoldersByTagsWhenTagListExceedsUrlLimitShouldReturnMatchingFolders() throws Exception {
    // Fixture: only TC100 of folder 3 carries the "component" key among folder 3's test cases
    var tagKeys = Stream.concat(
            IntStream.range(0, 1000).mapToObj("imported_label_%04d"::formatted),
            Stream.of("component"))
        .collect(Collectors.joining(","));
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_attribute_keys")
            .operation(FilterOperation.ANY)
            .value(tagKeys));
    assertTrue(objectMapper.writeValueAsBytes(rq).length > 8 * 1024,
        "the body must be bigger than the 8KB URL limit");

    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 3)].count_of_test_cases").value(1))
        .andExpect(jsonPath("$.items[?(@.id == 5)].count_of_test_cases").value(1));
  }

  @Test
  void searchFoldersByTagsWhenNoTagKeyMatchesShouldReturnEmptyPage() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_attribute_keys")
            .operation(FilterOperation.ANY)
            .value("no_such_tag,another_missing_tag"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void searchFoldersByTagsWhenHasOperationShouldCountTestCasesWithTheKey() throws Exception {
    // The tag filter of the Test Case Library sends HAS; only TC100 of folder 3 has "component"
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("id")
            .operation(FilterOperation.EQ)
            .value("3"))
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_attribute_keys")
            .operation(FilterOperation.HAS)
            .value("component"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(3))
        .andExpect(jsonPath("$.items[0].count_of_test_cases").value(1));
  }

  @Test
  void searchFoldersWhenPagingShouldReturnRequestedPageAndEchoParameters() throws Exception {
    var rq = new SearchCriteriaRQ()
        .sort("id")
        .order(Direction.DESC)
        .limit(2);
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].id").value(greaterThan(1)))
        .andExpect(jsonPath("$.limit").value(2))
        .andExpect(jsonPath("$.offset").value(0))
        .andExpect(jsonPath("$.sort").value("id"))
        .andExpect(jsonPath("$.order").value("DESC"))
        .andExpect(jsonPath("$.total_count").value(greaterThan(2)));
  }

  @Test
  void searchFoldersWhenSortFieldIsUnknownShouldReturnBadRequest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .sort("no_such_field")
        .order(Direction.ASC)
        .limit(10);
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void searchFoldersWhenFilterKeyIsUnknownShouldReturnBadRequest() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("no_such_filter")
            .operation(FilterOperation.EQ)
            .value("1"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void searchFoldersWhenProjectIdFilterPointsToAnotherProjectShouldReturnEmptyPage() throws Exception {
    var rq = new SearchCriteriaRQ()
        .addSearchCriteriaItem(new SearchCriteriaSearchCriteriaInner()
            .filterKey("project_id")
            .operation(FilterOperation.EQ)
            .value("9999"));
    mockMvc.perform(searchTestFolders(SUPERADMIN_PROJECT_KEY, rq)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void searchFoldersWhenProjectDoesNotExistShouldReturnNotFound() throws Exception {
    mockMvc.perform(searchTestFolders("no_such_project", new SearchCriteriaRQ())
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void getFoldersWhenListingByGetShouldNotBeSupportedAnymore() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/folder")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isMethodNotAllowed());
  }

  private MockHttpServletRequestBuilder searchTestFolders(String projectKey, SearchCriteriaRQ rq) {
    return post("/projects/" + projectKey + "/test-folders/searches")
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(rq));
  }

  private final JsonMapper requirementsMapper = JsonMapper.builder()
      .addModule(new JsonNullableJackson3Module())
      .build();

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
            .content(requirementsMapper.writeValueAsString(testCaseRQ))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();
    return requirementsMapper.readValue(result.getResponse().getContentAsString(),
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

  @Test
  void lockFolderTree_HeldUntilTransactionEnds_BlocksOtherSessionsForSameProjectOnly()
      throws SQLException {
    tmsTestFolderRepository.lockFolderTree(1L);

    // a separate connection, outside the test transaction that holds the lock
    try (var connection = dataSource.getConnection();
        var statement = connection.prepareStatement(
            "SELECT pg_try_advisory_xact_lock(hashtext('tms_folder_tree'), ?)")) {
      statement.setInt(1, 1);
      try (var rs = statement.executeQuery()) {
        rs.next();
        assertFalse(rs.getBoolean(1), "same project must wait for the lock holder");
      }
      statement.setInt(1, 2);
      try (var rs = statement.executeQuery()) {
        rs.next();
        assertTrue(rs.getBoolean(1), "another project is not blocked");
      }
    }
  }
}
