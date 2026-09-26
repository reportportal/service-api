package com.epam.reportportal.base.core.tms.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.service.TmsDisplayIdService;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsLifecycleActorType;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Runs the real generated {@link TmsTestCaseMapper} (the service tests mock it) to check that a PATCH, a PUT or a
 * duplicate does not touch the Draft/Ready lifecycle fields of the case.
 * <p>
 * Example: {@code PATCH {"name": "x"}} on a Draft AI case must leave it Draft.
 */
class TmsTestCaseMapperLifecycleTest {

  private TmsTestCaseMapper mapper;

  @BeforeEach
  void setUp() {
    // attributes are never mapped by the methods under test, so the attribute mapper can be a mock
    mapper = new TmsTestCaseMapperImpl(mock(TmsTestCaseAttributeMapper.class));
    var displayIdService = mock(TmsDisplayIdService.class);
    when(displayIdService.generateTestCaseDisplayId(1L)).thenReturn("TC1");
    ReflectionTestUtils.setField(mapper, "tmsDisplayIdService", displayIdService);
  }

  @Test
  void patch_ShouldKeepDraftStatus_WhenTheRequestHasNoStatus() {
    var existing = draftCaseMadeReadyByAgentHistory();
    var rq = TmsTestCaseRQ.builder().name("renamed").build();

    mapper.patch(existing, mapper.convertFromPatchRQ(1L, rq, null));

    assertEquals("renamed", existing.getName());
    assertEquals(TmsTestCaseStatus.DRAFT, existing.getStatus());
  }

  @Test
  void patch_ShouldApplyTheRequestedStatus() {
    var existing = draftCaseMadeReadyByAgentHistory();
    var rq = TmsTestCaseRQ.builder()
        .status(com.epam.reportportal.base.core.tms.dto.TmsTestCaseStatus.READY)
        .build();

    mapper.patch(existing, mapper.convertFromPatchRQ(1L, rq, null));

    assertEquals(TmsTestCaseStatus.READY, existing.getStatus());
  }

  @Test
  void patch_ShouldKeepModifiedByAgentAndReadyBy() {
    var existing = draftCaseMadeReadyByAgentHistory();
    existing.setReadyByType(TmsLifecycleActorType.USER);
    existing.setReadyByUserId(7L);
    var readyAt = Instant.parse("2026-11-01T10:00:00Z");
    existing.setReadyAt(readyAt);

    mapper.patch(existing, mapper.convertFromPatchRQ(1L, TmsTestCaseRQ.builder().name("renamed").build(), null));

    assertTrue(existing.isModifiedByAgent());
    assertEquals(TmsLifecycleActorType.USER, existing.getReadyByType());
    assertEquals(7L, existing.getReadyByUserId());
    assertEquals(readyAt, existing.getReadyAt());
  }

  @Test
  void update_ShouldKeepModifiedByAgentAndReadyBy() {
    var existing = draftCaseMadeReadyByAgentHistory();
    existing.setReadyByType(TmsLifecycleActorType.AUTO_READY);
    var readyAt = Instant.parse("2026-11-01T10:00:00Z");
    existing.setReadyAt(readyAt);

    mapper.update(existing, mapper.convertFromRQ(1L, TmsTestCaseRQ.builder().name("replaced").build(), null));

    assertEquals("replaced", existing.getName());
    assertTrue(existing.isModifiedByAgent());
    assertEquals(TmsLifecycleActorType.AUTO_READY, existing.getReadyByType());
    assertEquals(readyAt, existing.getReadyAt());
    assertEquals(TmsTestCaseStatus.DRAFT, existing.getStatus());
  }

  @Test
  void duplicateTestCase_ShouldNotInheritWhoMadeTheOriginalReady() {
    var original = draftCaseMadeReadyByAgentHistory();
    original.setStatus(TmsTestCaseStatus.READY);
    original.setReadyByType(TmsLifecycleActorType.AUTO_READY);
    original.setReadyAt(Instant.parse("2026-11-01T10:00:00Z"));

    var copy = mapper.duplicateTestCase(original, null);

    assertNull(copy.getReadyByType());
    assertNull(copy.getReadyByUserId());
    assertNull(copy.getReadyAt());
    assertEquals(false, copy.isModifiedByAgent());
  }

  private static TmsTestCase draftCaseMadeReadyByAgentHistory() {
    var project = new Project();
    project.setId(1L);
    var testCase = new TmsTestCase();
    testCase.setProject(project);
    testCase.setName("original");
    testCase.setStatus(TmsTestCaseStatus.DRAFT);
    testCase.setModifiedByAgent(true);
    return testCase;
  }
}
