package com.epam.reportportal.base.core.tms.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.statistics.FolderDuplicationStatistics;
import com.epam.reportportal.base.core.tms.statistics.TestCaseDuplicationStatistics;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.enhanced.TmsTestFolderWithTestCaseCountRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderWithCountOfTestCases;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestFolderRepository;
import com.epam.reportportal.base.core.tms.dto.NewTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderExportFileType;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.mapper.TmsTestFolderMapper;
import com.epam.reportportal.base.core.tms.mapper.exporter.TmsTestFolderExporter;
import com.epam.reportportal.base.core.tms.mapper.factory.TmsTestFolderExporterFactory;
import com.epam.reportportal.base.core.tms.validation.TestFolderIdValidator;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * Unit tests for TmsTestFolderServiceImpl.
 * Tests CRUD operations, hierarchy management, duplication, and export functionality.
 */
@ExtendWith(MockitoExtension.class)
class TmsTestFolderServiceImplTest {

  private final long projectId = 1L;
  private final long testFolderId = 2L;
  private final Pageable pageable = PageRequest.of(0, 10);
  // Additional fields for hierarchy tests
  private final Long rootFolderId = 10L;
  private final Long firstSubFolderId = 11L;
  private final Long secondSubFolderId = 12L;
  private final Long subSubFolderId = 13L;
  private final String testFolderName = "Test Folder Name";

  @Mock
  private TmsTestFolderMapper tmsTestFolderMapper;
  @Mock
  private TmsTestFolderRepository tmsTestFolderRepository;
  @Mock
  private TmsTestCaseService tmsTestCaseService;
  @Mock
  private TmsTestFolderExporterFactory tmsTestFolderExporterFactory;
  @Mock
  private TmsTestFolderExporter tmsTestFolderExporter;
  @Mock
  private TestFolderIdValidator testFolderIdValidator;
  @Mock
  private TmsTestFolderWithTestCaseCountRepository tmsTestFolderWithTestCaseCountRepository;
  @Mock
  private HttpServletResponse mockResponse;
  @Mock
  private Filter filter;
  @Mock
  private MembershipDetails membershipDetails;
  @Mock
  private ReportPortalUser user;
  @InjectMocks
  private TmsTestFolderServiceImpl sut;

  private TmsTestFolder testFolder;
  private TmsTestFolder parentTestFolder;
  private TmsTestFolder subFolder1;
  private TmsTestFolder subFolder2;
  private TmsTestFolderRQ testFolderRQ;
  private TmsTestFolderRQ testFolderRQWithParentId;
  private TmsTestFolderRQ testFolderRQWithNestedParentFolder;
  private TmsTestFolderRQ testFolderRQWithRootParentFolder;
  private TmsTestFolderRS testFolderRS;
  private TmsTestFolder rootFolder;
  private TmsTestFolder firstSubfolder;
  private TmsTestFolder secondSubfolder;
  private TmsTestFolder subSubFolder;
  private List<TmsTestFolder> allFolders;
  private NewTestFolderRQ newTestFolderRQ;
  private TmsTestCaseRQ testCaseRQ;
  private Project project;

  @BeforeEach
  void setUp() {
    lenient().when(membershipDetails.getProjectId()).thenReturn(projectId);
    project = new Project();
    project.setId(projectId);

    parentTestFolder = new TmsTestFolder();
    parentTestFolder.setId(3L);
    parentTestFolder.setName("Parent Folder");
    parentTestFolder.setDescription("Parent Description");
    parentTestFolder.setProject(project);
    parentTestFolder.setSubFolders(new ArrayList<>());
    parentTestFolder.setIndex(0);

    // Create subfolders for testing
    subFolder1 = new TmsTestFolder();
    subFolder1.setId(4L);
    subFolder1.setName("Sub Folder 1");
    subFolder1.setParentTestFolder(parentTestFolder);
    subFolder1.setSubFolders(new ArrayList<>());
    subFolder1.setIndex(0);

    subFolder2 = new TmsTestFolder();
    subFolder2.setId(5L);
    subFolder2.setName("Sub Folder 2");
    subFolder2.setParentTestFolder(parentTestFolder);
    subFolder2.setSubFolders(new ArrayList<>());
    subFolder2.setIndex(1);

    parentTestFolder.getSubFolders().addAll(Arrays.asList(subFolder1, subFolder2));

    testFolder = new TmsTestFolder();
    testFolder.setId(testFolderId);
    testFolder.setName("Test Folder");
    testFolder.setDescription("Test Description");
    testFolder.setProject(project);
    testFolder.setParentTestFolder(parentTestFolder);
    testFolder.setSubFolders(new ArrayList<>());
    testFolder.setIndex(0);

    // Test folder RQ with existing parent ID
    testFolderRQWithParentId = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolderId(3L)
        .build();

    // Test folder RQ with new nested parent folder to create
    testFolderRQWithNestedParentFolder = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent Folder")
            .parentTestFolderId(5L) // This parent will have parent with ID 5
            .build())
        .build();

    // Test folder RQ with new root parent folder to create
    testFolderRQWithRootParentFolder = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent Folder")
            .build())
        .build();

    // Test folder RQ without parent
    testFolderRQ = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .build();

    testFolderRS = TmsTestFolderRS.builder()
        .id(testFolderId)
        .name("Test Folder")
        .description("Test Description")
        .countOfTestCases(0L)
        .build();

    newTestFolderRQ = NewTestFolderRQ.builder()
        .name(testFolderName)
        .build();

    testCaseRQ = TmsTestCaseRQ.builder()
        .name("Test Case")
        .description("Test case description")
        .build();

    // Setup for hierarchy tests
    rootFolder = new TmsTestFolder();
    rootFolder.setId(rootFolderId);
    rootFolder.setName("Root Folder");
    rootFolder.setDescription("Root folder description");
    rootFolder.setProject(project);
    rootFolder.setSubFolders(new ArrayList<>());
    rootFolder.setIndex(0);

    firstSubfolder = new TmsTestFolder();
    firstSubfolder.setId(firstSubFolderId);
    firstSubfolder.setName("Sub Folder 1");
    firstSubfolder.setDescription("Sub folder 1 description");
    firstSubfolder.setProject(project);
    firstSubfolder.setParentTestFolder(rootFolder);
    firstSubfolder.setSubFolders(new ArrayList<>());
    firstSubfolder.setIndex(0);

    secondSubfolder = new TmsTestFolder();
    secondSubfolder.setId(secondSubFolderId);
    secondSubfolder.setName("Sub Folder 2");
    secondSubfolder.setDescription("Sub folder 2 description");
    secondSubfolder.setProject(project);
    secondSubfolder.setParentTestFolder(rootFolder);
    secondSubfolder.setSubFolders(new ArrayList<>());
    secondSubfolder.setIndex(1);

    subSubFolder = new TmsTestFolder();
    subSubFolder.setId(subSubFolderId);
    subSubFolder.setName("Sub Sub Folder");
    subSubFolder.setDescription("Sub sub folder description");
    subSubFolder.setProject(project);
    subSubFolder.setParentTestFolder(firstSubfolder);
    subSubFolder.setSubFolders(new ArrayList<>());
    subSubFolder.setIndex(0);

    allFolders = Arrays.asList(rootFolder, firstSubfolder, secondSubfolder, subSubFolder);

    sut.setTmsTestCaseService(tmsTestCaseService);
  }

  @Test
  void testCreateWithoutParent_WithoutIndex() {
    // Arrange
    testFolder.setParentTestFolder(null);

    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQ)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(5);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, testFolderRQ);

    // Assert
    assertNotNull(result);
    assertEquals(testFolderRS.getId(), result.getId());
    assertEquals(6, testFolder.getIndex());

    verify(tmsTestFolderRepository).findMaxIndex(projectId, null);
    verify(tmsTestFolderRepository, never()).shiftIndexes(anyLong(), any(), anyInt(), anyInt());
    verify(tmsTestFolderRepository).save(testFolder);
  }


  @Test
  void testCreateWithoutParent_WithIndex() {
    // Arrange
    testFolder.setParentTestFolder(null);

    TmsTestFolderRQ rqWithIndex = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .index(2)
        .build();

    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithIndex)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(4);
    doNothing().when(tmsTestFolderRepository).shiftIndexes(projectId, null, 2, 1);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, rqWithIndex);

    // Assert
    assertNotNull(result);
    assertEquals(2, testFolder.getIndex());

    verify(tmsTestFolderRepository).shiftIndexes(projectId, null, 2, 1);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testCreateWithoutParent_FirstFolder() {
    // Arrange
    testFolder.setParentTestFolder(null);

    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQ)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(null);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, testFolderRQ);

    // Assert
    assertNotNull(result);
    assertEquals(0, testFolder.getIndex());

    verify(tmsTestFolderRepository).findMaxIndex(projectId, null);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testCreateWithExistingParentId() {
    // Arrange
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithParentId)).thenReturn(testFolder);
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(3);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, testFolderRQWithParentId);

    // Assert
    assertNotNull(result);
    assertEquals(4, testFolder.getIndex());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(3L, projectId);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, 3L);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testCreateWithNewNestedParentFolder() {
    // Arrange
    testFolder.setParentTestFolder(null);

    TmsTestFolder grandparent = new TmsTestFolder();
    grandparent.setId(5L);

    TmsTestFolder newParentFolder = new TmsTestFolder();
    newParentFolder.setId(3L);
    newParentFolder.setName("New Parent Folder");
    newParentFolder.setProject(project);
    newParentFolder.setParentTestFolder(grandparent);
    newParentFolder.setSubFolders(new ArrayList<>());

    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithNestedParentFolder))
        .thenReturn(testFolder);
    when(tmsTestFolderRepository.existsByIdAndProjectId(5L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertToTestFolder(projectId,
        testFolderRQWithNestedParentFolder.getParentTestFolder()))
        .thenReturn(newParentFolder);

    when(tmsTestFolderRepository.findMaxIndex(projectId, 5L)).thenReturn(2);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(1);

    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(newParentFolder, testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, testFolderRQWithNestedParentFolder);

    // Assert
    assertNotNull(result);
    assertEquals(3, newParentFolder.getIndex());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(5L, projectId);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, 5L);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, 3L);
    verify(tmsTestFolderRepository, times(2)).save(any(TmsTestFolder.class));
  }


  @Test
  void testCreateWithNewRootParentFolder() {
    // Arrange
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithRootParentFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertToTestFolder(projectId, testFolderRQWithRootParentFolder.getParentTestFolder()))
        .thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(4).thenReturn(1);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class))).thenReturn(parentTestFolder, testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, testFolderRQWithRootParentFolder);

    // Assert
    assertNotNull(result);
    assertEquals(5, parentTestFolder.getIndex());

    verify(tmsTestFolderRepository, times(2)).findMaxIndex(eq(projectId), any());
    verify(tmsTestFolderRepository, times(2)).save(any(TmsTestFolder.class));
  }

  @Test
  void testCreateWithBothParentIdAndParentFolder() {
    // Arrange
    TmsTestFolderRQ rqWithBothParents = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolderId(3L)
        .parentTestFolder(NewTestFolderRQ.builder().name("Parent Folder").build())
        .build();

    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithBothParents)).thenReturn(testFolder);

    // Act & Assert
    assertThrows(ReportPortalException.class, () ->
        sut.create(projectId, rqWithBothParents));

    verify(tmsTestFolderMapper).convertFromRQ(projectId, rqWithBothParents);
    verify(tmsTestFolderRepository, never()).save(any(TmsTestFolder.class));
  }

  @Test
  void testCreateWithParentFolderButNoName() {
    // Arrange
    TmsTestFolderRQ rqWithEmptyParentName = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolder(NewTestFolderRQ.builder().build()) // no name set
        .build();

    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithEmptyParentName)).thenReturn(testFolder);

    // Act & Assert
    assertThrows(ReportPortalException.class, () ->
        sut.create(projectId, rqWithEmptyParentName));

    verify(tmsTestFolderMapper).convertFromRQ(projectId, rqWithEmptyParentName);
    verify(tmsTestFolderRepository, never()).save(any(TmsTestFolder.class));
  }

  @Test
  void testUpdate_NoIndexChange() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithParentId)).thenReturn(
        new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, testFolderRQWithParentId);

    // Assert
    assertNotNull(result);
    assertEquals(testFolderRS.getId(), result.getId());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(3L, projectId);
    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper).update(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderRepository, never()).shiftIndexes(anyLong(), any(), anyInt(), anyInt());
    verify(tmsTestFolderRepository).save(testFolder);
    verify(tmsTestFolderRepository, never()).lockFolderTree(anyLong());
  }

  @Test
  void testUpdate_WithIndexChange_SameParent() {
    // Arrange
    testFolder.setIndex(2);
    TmsTestFolderRQ rqWithNewIndex = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .parentTestFolderId(3L)
        .index(5)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithNewIndex)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(6);
    doNothing().when(tmsTestFolderRepository).shiftIndexesBetween(projectId, 3L, 3, 5, -1);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, rqWithNewIndex);

    // Assert
    assertNotNull(result);
    assertEquals(5, testFolder.getIndex());

    verify(tmsTestFolderRepository).shiftIndexesBetween(projectId, 3L, 3, 5, -1);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testCreateWithoutParent_WithIndexBeyondEnd_ClampsToMaxPlusOne() {
    testFolder.setParentTestFolder(null);
    var rq = TmsTestFolderRQ.builder().name("Test Folder").index(10_000).build();

    when(tmsTestFolderMapper.convertFromRQ(projectId, rq)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(4);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    sut.create(projectId, rq);

    assertEquals(5, testFolder.getIndex());
    verify(tmsTestFolderRepository).shiftIndexes(projectId, null, 5, 1);
  }

  @Test
  void testCreateWithoutParent_WithNegativeIndex_ClampsToZero() {
    testFolder.setParentTestFolder(null);
    var rq = TmsTestFolderRQ.builder().name("Test Folder").index(-5).build();

    when(tmsTestFolderMapper.convertFromRQ(projectId, rq)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(4);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    sut.create(projectId, rq);

    assertEquals(0, testFolder.getIndex());
    verify(tmsTestFolderRepository).shiftIndexes(projectId, null, 0, 1);
  }

  @Test
  void testUpdate_WithIndexBeyondEnd_SameParent_ClampsToMax() {
    testFolder.setIndex(2);
    var rq = TmsTestFolderRQ.builder().name("Test Folder").parentTestFolderId(3L).index(99)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rq)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(4);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    sut.update(projectId, testFolderId, rq);

    assertEquals(4, testFolder.getIndex());
    verify(tmsTestFolderRepository).shiftIndexesBetween(projectId, 3L, 3, 4, -1);
  }

  @Test
  void testUpdate_WithIndexChange_MoveBackward() {
    // Arrange
    testFolder.setIndex(5);
    TmsTestFolderRQ rqWithNewIndex = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .parentTestFolderId(3L)
        .index(2)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithNewIndex)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(6);
    doNothing().when(tmsTestFolderRepository).shiftIndexesBetween(projectId, 3L, 2, 4, 1);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, rqWithNewIndex);

    // Assert
    assertNotNull(result);
    assertEquals(2, testFolder.getIndex());

    verify(tmsTestFolderRepository).shiftIndexesBetween(projectId, 3L, 2, 4, 1);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testUpdate_WithParentChange() {
    // Arrange
    testFolder.setIndex(2);
    Long oldParentId = 3L;
    Long newParentId = 5L;

    testFolder.setParentTestFolder(parentTestFolder);

    TmsTestFolder newParent = new TmsTestFolder();
    newParent.setId(newParentId);

    TmsTestFolderRQ rqWithNewParent = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .parentTestFolderId(newParentId)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithNewParent)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(newParentId, projectId)).thenReturn(true);

    // Mock convertFromId for BOTH old parent restoration AND new parent setting
    when(tmsTestFolderMapper.convertFromId(oldParentId)).thenReturn(parentTestFolder);
    when(tmsTestFolderMapper.convertFromId(newParentId)).thenReturn(newParent);

    doNothing().when(tmsTestFolderRepository).shiftIndexes(projectId, oldParentId, 3, -1);
    when(tmsTestFolderRepository.findMaxIndex(projectId, newParentId)).thenReturn(4);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, rqWithNewParent);

    // Assert
    assertNotNull(result);
    assertEquals(5, testFolder.getIndex());

    verify(tmsTestFolderRepository).shiftIndexes(projectId, oldParentId, 3, -1);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, newParentId);
    verify(tmsTestFolderMapper).convertFromId(oldParentId); // Restore old parent
    verify(tmsTestFolderMapper).convertFromId(newParentId); // Set new parent
    verify(tmsTestFolderRepository).save(testFolder);
    // The move is serialized with folder sync before the cycle check reads the hierarchy
    var order = inOrder(tmsTestFolderRepository);
    order.verify(tmsTestFolderRepository).lockFolderTree(projectId);
    order.verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, testFolderId);
  }

  @Test
  void testUpdate_WithParentChangeAndIndex() {
    // Arrange
    testFolder.setIndex(2);
    Long oldParentId = 3L;
    Long newParentId = 5L;

    testFolder.setParentTestFolder(parentTestFolder);

    TmsTestFolder newParent = new TmsTestFolder();
    newParent.setId(newParentId);

    TmsTestFolderRQ rqWithNewParentAndIndex = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .parentTestFolderId(newParentId)
        .index(3)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithNewParentAndIndex)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.existsByIdAndProjectId(newParentId, projectId)).thenReturn(true);

    // Mock convertFromId for BOTH old parent restoration AND new parent setting
    when(tmsTestFolderMapper.convertFromId(oldParentId)).thenReturn(parentTestFolder);
    when(tmsTestFolderMapper.convertFromId(newParentId)).thenReturn(newParent);

    doNothing().when(tmsTestFolderRepository).shiftIndexes(projectId, oldParentId, 3, -1);
    when(tmsTestFolderRepository.findMaxIndex(projectId, newParentId)).thenReturn(4);
    doNothing().when(tmsTestFolderRepository).shiftIndexes(projectId, newParentId, 3, 1);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, rqWithNewParentAndIndex);

    // Assert
    assertNotNull(result);
    assertEquals(3, testFolder.getIndex());

    verify(tmsTestFolderRepository).shiftIndexes(projectId, oldParentId, 3, -1);
    verify(tmsTestFolderRepository).shiftIndexes(projectId, newParentId, 3, 1);
    verify(tmsTestFolderMapper).convertFromId(oldParentId); // Restore old parent
    verify(tmsTestFolderMapper).convertFromId(newParentId); // Set new parent
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testUpdateWhenFolderNotFound() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithParentId)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(2);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, testFolderRQWithParentId);

    // Assert
    assertNotNull(result);
    assertEquals(testFolderRS.getId(), result.getId());

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper, never()).update(any(), any());
    verify(tmsTestFolderRepository).existsByIdAndProjectId(3L, projectId);
    verify(tmsTestFolderMapper).convertFromRQ(projectId, testFolderRQWithParentId);
    verify(tmsTestFolderMapper).convertFromId(3L);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testUpdateWithNullParent() {
    // Arrange
    TmsTestFolderRQ rqWithNullParent = TmsTestFolderRQ.builder()
        .name("Test Folder")
        .description("Test Description")
        .parentTestFolder(null)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, rqWithNullParent)).thenReturn(
        new TmsTestFolder());
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, rqWithNullParent);

    // Assert
    assertNotNull(result);
    assertNull(testFolder.getParentTestFolder());

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper).update(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderRepository).save(testFolder);
    verify(tmsTestFolderMapper).convertFromTmsTestFolderToRS(testFolder);
  }

  @Test
  void testUpdateWithNewNestedParentFolder() {
    // Arrange
    testFolder.setParentTestFolder(null);

    TmsTestFolder grandparent = new TmsTestFolder();
    grandparent.setId(5L);

    TmsTestFolder newParentFolder = new TmsTestFolder();
    newParentFolder.setId(3L);
    newParentFolder.setName("New Parent Folder");
    newParentFolder.setProject(project);
    newParentFolder.setParentTestFolder(grandparent);
    newParentFolder.setSubFolders(new ArrayList<>());

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderRepository.existsByIdAndProjectId(5L, projectId))
        .thenReturn(true);
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithNestedParentFolder))
        .thenReturn(new TmsTestFolder());
    when(tmsTestFolderMapper.convertToTestFolder(projectId,
        testFolderRQWithNestedParentFolder.getParentTestFolder()))
        .thenReturn(newParentFolder);

    when(tmsTestFolderRepository.findMaxIndex(projectId, 5L)).thenReturn(1);

    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(newParentFolder, testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, testFolderRQWithNestedParentFolder);

    // Assert
    assertNotNull(result);

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderRepository).existsByIdAndProjectId(5L, projectId);
    verify(tmsTestFolderMapper).update(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderMapper).convertToTestFolder(projectId,
        testFolderRQWithNestedParentFolder.getParentTestFolder());
    verify(tmsTestFolderRepository).findMaxIndex(projectId, 5L);
    verify(tmsTestFolderRepository, times(2)).save(any(TmsTestFolder.class));
    verify(tmsTestFolderMapper).convertFromTmsTestFolderToRS(testFolder);
    // Creating the new parent is a write, so the folder tree is locked before it
    var order = inOrder(tmsTestFolderRepository);
    order.verify(tmsTestFolderRepository).lockFolderTree(projectId);
    order.verify(tmsTestFolderRepository).save(newParentFolder);
    verify(tmsTestFolderRepository, times(1)).lockFolderTree(projectId);
  }

  @Test
  void testUpdateWithNewRootParentFolder() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQWithRootParentFolder)).thenReturn(
        new TmsTestFolder());
    when(tmsTestFolderMapper.convertToTestFolder(projectId, testFolderRQWithRootParentFolder.getParentTestFolder()))
        .thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(3);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class))).thenReturn(parentTestFolder, testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.update(projectId, testFolderId, testFolderRQWithRootParentFolder);

    // Assert
    assertNotNull(result);

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper).update(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderMapper).convertToTestFolder(projectId, testFolderRQWithRootParentFolder.getParentTestFolder());
    verify(tmsTestFolderRepository, times(2)).save(any(TmsTestFolder.class));
    verify(tmsTestFolderMapper).convertFromTmsTestFolderToRS(testFolder);
  }

  @Test
  void testPatch() {
    // Arrange
    TmsTestFolderRQ patchRQ = TmsTestFolderRQ.builder()
        .name("Updated Name")
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderMapper.convertFromRQ(projectId, patchRQ)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.patch(projectId, testFolderId, patchRQ);

    // Assert
    assertNotNull(result);

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper).patch(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderRepository).save(testFolder);
    verify(tmsTestFolderMapper).convertFromTmsTestFolderToRS(testFolder);
    verify(tmsTestFolderRepository, never()).lockFolderTree(anyLong());
  }

  @Test
  void testPatch_MoveToOtherParent_LocksFolderTreeBeforeCycleCheck() {
    var patchRQ = TmsTestFolderRQ.builder().parentTestFolderId(5L).build();
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderRepository.existsByIdAndProjectId(5L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromRQ(projectId, patchRQ)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    sut.patch(projectId, testFolderId, patchRQ);

    var order = inOrder(tmsTestFolderRepository);
    order.verify(tmsTestFolderRepository).lockFolderTree(projectId);
    order.verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, testFolderId);
  }

  @Test
  void testPatchWithParentId() {
    // Arrange
    TmsTestFolderRQ patchRQWithParentId = TmsTestFolderRQ.builder()
        .parentTestFolderId(3L)
        .build();

    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderMapper.convertFromRQ(projectId, patchRQWithParentId)).thenReturn(new TmsTestFolder());
    when(tmsTestFolderMapper.convertFromId(3L)).thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.patch(projectId, testFolderId, patchRQWithParentId);

    // Assert
    assertNotNull(result);

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderRepository).existsByIdAndProjectId(3L, projectId);
    verify(tmsTestFolderMapper).patch(eq(testFolder), any(TmsTestFolder.class));
    verify(tmsTestFolderMapper).convertFromId(3L);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testPatchWhenFolderNotFound() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.empty());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.patch(projectId, testFolderId, testFolderRQ));

    assertTrue(exception.getMessage().contains(
        String.format("Test Folder with id: %d for project: %d", testFolderId, projectId)));

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
    verify(tmsTestFolderMapper, never()).patch(any(), any());
    verify(tmsTestFolderRepository, never()).save(any());
  }

  @Test
  void testGetById() {
    // Arrange
    TmsTestFolderWithCountOfTestCases folderWithCount = new TmsTestFolderWithCountOfTestCases(
        parentTestFolder, 3L);

    when(tmsTestFolderRepository.findByIdWithCountOfTestCases(projectId, 3L))
        .thenReturn(Optional.of(folderWithCount));
    when(tmsTestFolderMapper.convertFromTmsTestFolderWithCountOfTestCasesToRS(folderWithCount))
        .thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.getById(projectId, 3L);

    // Assert
    assertNotNull(result);
    assertEquals(testFolderRS.getId(), result.getId());

    verify(tmsTestFolderRepository).findByIdWithCountOfTestCases(projectId, 3L);
    verify(tmsTestFolderMapper).convertFromTmsTestFolderWithCountOfTestCasesToRS(folderWithCount);
  }

  @Test
  void testGetByIdWhenFolderNotFound() {
    // Arrange
    when(tmsTestFolderRepository.findByIdWithCountOfTestCases(projectId, testFolderId))
        .thenReturn(Optional.empty());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.getById(projectId, testFolderId));

    assertTrue(exception.getMessage().contains(
        String.format("'Test Folder with id: %d for project: %d'", testFolderId, projectId)));

    verify(tmsTestFolderRepository).findByIdWithCountOfTestCases(projectId, testFolderId);
    verify(tmsTestFolderMapper, never()).convertFromTmsTestFolderWithCountOfTestCasesToRS(any());
  }

  @Test
  void testGetFoldersByCriteria() {
    // Arrange
    TmsTestFolderWithCountOfTestCases folder1 = new TmsTestFolderWithCountOfTestCases(testFolder,
        2L);
    TmsTestFolderWithCountOfTestCases folder2 = new TmsTestFolderWithCountOfTestCases(
        parentTestFolder, 1L);

    org.springframework.data.domain.Page<TmsTestFolderWithCountOfTestCases> folderPage =
        new PageImpl<>(Arrays.asList(folder1, folder2), pageable, 2);

    Page<TmsTestFolderRS> folderRSPage = new Page<>(
        Arrays.asList(testFolderRS, testFolderRS),
        10L, 0L, 2L
    );

    when(tmsTestFolderWithTestCaseCountRepository.findAllByProjectIdAndFilterWithCountOfTestCases(
        projectId, filter, pageable))
        .thenReturn(folderPage);
    when(tmsTestFolderMapper.convert(folderPage))
        .thenReturn(folderRSPage);

    // Act
    Page<TmsTestFolderRS> result = sut.getFoldersByCriteria(projectId, filter, pageable);

    // Assert
    assertNotNull(result);
    assertEquals(2, result.getContent().size());

    verify(tmsTestFolderWithTestCaseCountRepository).findAllByProjectIdAndFilterWithCountOfTestCases(
        projectId, filter, pageable);
    verify(tmsTestFolderMapper).convert(folderPage);
  }

  @Test
  void testGetFoldersByCriteriaEmptyPage() {
    // Arrange
    org.springframework.data.domain.Page<TmsTestFolderWithCountOfTestCases> emptyPage =
        new PageImpl<>(Collections.emptyList(), pageable, 0);

    Page<TmsTestFolderRS> emptyRSPage = new Page<>(
        Collections.emptyList(), 10L, 0L, 0L
    );

    when(tmsTestFolderWithTestCaseCountRepository.findAllByProjectIdAndFilterWithCountOfTestCases(
        projectId, filter, pageable))
        .thenReturn(emptyPage);
    when(tmsTestFolderMapper.convert(emptyPage))
        .thenReturn(emptyRSPage);

    // Act
    Page<TmsTestFolderRS> result = sut.getFoldersByCriteria(projectId, filter, pageable);

    // Assert
    assertNotNull(result);
    assertEquals(0, result.getContent().size());

    verify(tmsTestFolderWithTestCaseCountRepository).findAllByProjectIdAndFilterWithCountOfTestCases(
        projectId, filter, pageable);
    verify(tmsTestFolderMapper).convert(emptyPage);
  }

  @Test
  void testDelete() {
    var membershipDetails = mock(MembershipDetails.class);
    var user = mock(ReportPortalUser.class);
    // Arrange
    testFolder.setIndex(3);
    testFolder.setParentTestFolder(parentTestFolder);

    when(membershipDetails.getProjectId())
        .thenReturn(projectId);
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    doNothing().when(tmsTestCaseService).deleteByTestFolderId(membershipDetails, user, testFolderId);
    doNothing().when(tmsTestFolderRepository).deleteTestFolderWithSubfoldersById(projectId, testFolderId);
    doNothing().when(tmsTestFolderRepository).shiftIndexes(projectId, 3L, 4, -1);

    // Act
    sut.delete(membershipDetails, user, testFolderId);

    // Assert
    verify(tmsTestCaseService).deleteByTestFolderId(membershipDetails, user, testFolderId);
    verify(tmsTestFolderRepository).deleteTestFolderWithSubfoldersById(projectId, testFolderId);
    verify(tmsTestFolderRepository).shiftIndexes(projectId, 3L, 4, -1);
  }

  @Test
  void testDelete_WithNullIndex() {
    var membershipDetails = mock(MembershipDetails.class);
    var user = mock(ReportPortalUser.class);
    // Arrange
    testFolder.setIndex(null);
    testFolder.setParentTestFolder(parentTestFolder);

    when(membershipDetails.getProjectId())
        .thenReturn(projectId);
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));
    doNothing().when(tmsTestCaseService).deleteByTestFolderId(membershipDetails, user, testFolderId);
    doNothing().when(tmsTestFolderRepository).deleteTestFolderWithSubfoldersById(projectId, testFolderId);

    // Act
    sut.delete(membershipDetails, user, testFolderId);

    // Assert
    verify(tmsTestCaseService).deleteByTestFolderId(membershipDetails, user, testFolderId);
    verify(tmsTestFolderRepository).deleteTestFolderWithSubfoldersById(projectId, testFolderId);
    verify(tmsTestFolderRepository, never()).shiftIndexes(anyLong(), any(), anyInt(), anyInt());
  }

  @Test
  void testExistsById_WhenFolderExists() {
    // Arrange
    when(tmsTestFolderRepository.existsByIdAndProjectId(testFolderId, projectId))
        .thenReturn(true);

    // Act
    var result = sut.existsById(projectId, testFolderId);

    // Assert
    assertTrue(result);
    verify(tmsTestFolderRepository).existsByIdAndProjectId(testFolderId, projectId);
  }

  @Test
  void testExistsById_WhenFolderDoesNotExist() {
    // Arrange
    when(tmsTestFolderRepository.existsByIdAndProjectId(testFolderId, projectId))
        .thenReturn(false);

    // Act
    var result = sut.existsById(projectId, testFolderId);

    // Assert
    assertFalse(result);
    verify(tmsTestFolderRepository).existsByIdAndProjectId(testFolderId, projectId);
  }

  @Test
  void testCreateWithNewTestFolderRQ() {
    // Arrange
    testFolder.setParentTestFolder(null);

    when(tmsTestFolderMapper.convertToRQ(newTestFolderRQ)).thenReturn(testFolderRQ);
    when(tmsTestFolderMapper.convertFromRQ(projectId, testFolderRQ)).thenReturn(testFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(2);
    when(tmsTestFolderRepository.save(testFolder)).thenReturn(testFolder);
    when(tmsTestFolderMapper.convertFromTmsTestFolderToRS(testFolder)).thenReturn(testFolderRS);

    // Act
    TmsTestFolderRS result = sut.create(projectId, newTestFolderRQ);

    // Assert
    assertNotNull(result);
    assertEquals(testFolderRS.getId(), result.getId());

    verify(tmsTestFolderMapper).convertToRQ(newTestFolderRQ);
    verify(tmsTestFolderMapper).convertFromRQ(projectId, testFolderRQ);
    verify(tmsTestFolderRepository).save(testFolder);
  }

  @Test
  void testResolveTestFolderRQ_WithTestFolderId() {
    // Arrange
    doNothing().when(testFolderIdValidator).validate(testFolderId, null);

    // Act
    sut.resolveTestFolderRQ(testCaseRQ, testFolderId, null);

    // Assert
    assertEquals(testFolderId, testCaseRQ.getTestFolderId());
    assertNull(testCaseRQ.getTestFolder());

    verify(testFolderIdValidator).validate(testFolderId, null);
  }

  @Test
  void testResolveTestFolderRQ_WithTestFolderName() {
    // Arrange
    doNothing().when(testFolderIdValidator).validate(null, testFolderName);
    when(tmsTestFolderMapper.convertToTmsTestCaseTestFolderRQ(testFolderName))
        .thenReturn(newTestFolderRQ);

    // Act
    sut.resolveTestFolderRQ(testCaseRQ, null, testFolderName);

    // Assert
    assertNull(testCaseRQ.getTestFolderId());
    assertEquals(newTestFolderRQ, testCaseRQ.getTestFolder());

    verify(testFolderIdValidator).validate(null, testFolderName);
    verify(tmsTestFolderMapper).convertToTmsTestCaseTestFolderRQ(testFolderName);
  }

  @Test
  void testResolveTestFolderRQ_WithNullRequest() {
    // Arrange
    doNothing().when(testFolderIdValidator).validate(testFolderId, testFolderName);

    // Act
    sut.resolveTestFolderRQ(null, testFolderId, testFolderName);

    // Assert
    verify(testFolderIdValidator).validate(testFolderId, testFolderName);
    verify(tmsTestFolderMapper, never()).convertToTmsTestCaseTestFolderRQ(any());
  }

  @Test
  void testResolveTestFolderRQ_ValidationFailure() {
    // Arrange
    doThrow(ReportPortalException.class).when(testFolderIdValidator)
        .validate(testFolderId, testFolderName);

    // Act & Assert
    assertThrows(ReportPortalException.class, () ->
        sut.resolveTestFolderRQ(testCaseRQ, testFolderId, testFolderName));

    verify(testFolderIdValidator).validate(testFolderId, testFolderName);
    verify(tmsTestFolderMapper, never()).convertToTmsTestCaseTestFolderRQ(any());
  }

  @Test
  void testFindFolderWithFullHierarchy_Success() {
    // Arrange
    List<Long> folderIds = Arrays.asList(rootFolderId, firstSubFolderId, secondSubFolderId,
        subSubFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(allFolders);

    // Act
    TmsTestFolder result = sut.findFolderWithFullHierarchy(projectId, rootFolderId);

    // Assert
    assertNotNull(result);
    assertEquals(rootFolderId, result.getId());
    assertEquals("Root Folder", result.getName());

    assertNotNull(result.getSubFolders());
    assertEquals(2, result.getSubFolders().size());

    TmsTestFolder resultSubFolder1 = result.getSubFolders().stream()
        .filter(f -> f.getId().equals(firstSubFolderId))
        .findFirst()
        .orElse(null);

    assertNotNull(resultSubFolder1);
    assertNotNull(resultSubFolder1.getSubFolders());
    assertEquals(1, resultSubFolder1.getSubFolders().size());
    assertEquals(subSubFolderId, resultSubFolder1.getSubFolders().getFirst().getId());

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderRepository).findAllById(folderIds);
  }

  @Test
  void testFindFolderWithFullHierarchy_EmptyIdsList() {
    // Arrange
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(Collections.emptyList());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.findFolderWithFullHierarchy(projectId, rootFolderId));

    assertTrue(exception.getMessage().contains(
        String.format("'Test Folder with id: %d for project: %d'", rootFolderId, projectId)));

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderRepository, never()).findAllById(anyList());
  }

  @Test
  void testFindFolderWithFullHierarchy_FolderNotFound() {
    // Arrange
    Long nonExistentFolderId = 999L;
    List<Long> folderIds = Arrays.asList(rootFolderId, firstSubFolderId, secondSubFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, nonExistentFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Arrays.asList(rootFolder, firstSubfolder, secondSubfolder));

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.findFolderWithFullHierarchy(projectId, nonExistentFolderId));

    assertTrue(exception.getMessage().contains(
        String.format("'Test Folder with id: %d for project: %d'", nonExistentFolderId,
            projectId)));

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, nonExistentFolderId);
    verify(tmsTestFolderRepository).findAllById(folderIds);
  }

  @Test
  void testExportFolderById_Success() {
    // Arrange
    TmsTestFolderExportFileType fileType = TmsTestFolderExportFileType.CSV;

    List<Long> folderIds = Arrays.asList(rootFolderId, firstSubFolderId, secondSubFolderId,
        subSubFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(allFolders);
    when(tmsTestFolderExporterFactory.getExporter(fileType)).thenReturn(tmsTestFolderExporter);
    doNothing().when(tmsTestFolderExporter).export(any(TmsTestFolder.class), eq(mockResponse));

    // Act
    sut.exportFolderById(projectId, rootFolderId, fileType, mockResponse);

    // Assert
    ArgumentCaptor<TmsTestFolder> folderCaptor = ArgumentCaptor.forClass(TmsTestFolder.class);
    verify(tmsTestFolderExporter).export(folderCaptor.capture(), eq(mockResponse));

    TmsTestFolder exportedFolder = folderCaptor.getValue();
    assertNotNull(exportedFolder);
    assertEquals(rootFolderId, exportedFolder.getId());

    assertNotNull(exportedFolder.getSubFolders());
    assertEquals(2, exportedFolder.getSubFolders().size());

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderRepository).findAllById(folderIds);
    verify(tmsTestFolderExporterFactory).getExporter(fileType);
  }

  @Test
  void testExportFolderById_FolderNotFound() {
    // Arrange
    TmsTestFolderExportFileType fileType = TmsTestFolderExportFileType.CSV;
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(Collections.emptyList());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.exportFolderById(projectId, rootFolderId, fileType, mockResponse));

    assertTrue(exception.getMessage().contains(
        String.format("'Test Folder with id: %d for project: %d'", rootFolderId, projectId)));

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderExporter, never()).export(any(), any());
  }

  @Test
  void testExportFolderById_ComplexHierarchy() {
    // Arrange
    TmsTestFolderExportFileType fileType = TmsTestFolderExportFileType.CSV;

    TmsTestFolder subSubFolder2 = new TmsTestFolder();
    subSubFolder2.setId(14L);
    subSubFolder2.setName("Sub Sub Folder 2");
    subSubFolder2.setParentTestFolder(secondSubfolder);
    subSubFolder2.setSubFolders(new ArrayList<>());

    List<TmsTestFolder> complexHierarchy = new ArrayList<>(allFolders);
    complexHierarchy.add(subSubFolder2);

    List<Long> folderIds = Arrays.asList(rootFolderId, firstSubFolderId, secondSubFolderId,
        subSubFolderId, 14L);

    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(complexHierarchy);

    when(tmsTestFolderExporterFactory.getExporter(fileType)).thenReturn(tmsTestFolderExporter);
    doNothing().when(tmsTestFolderExporter).export(any(TmsTestFolder.class), eq(mockResponse));

    // Act
    sut.exportFolderById(projectId, rootFolderId, fileType, mockResponse);

    // Assert
    ArgumentCaptor<TmsTestFolder> folderCaptor = ArgumentCaptor.forClass(TmsTestFolder.class);
    verify(tmsTestFolderExporter).export(folderCaptor.capture(), eq(mockResponse));

    TmsTestFolder exportedFolder = folderCaptor.getValue();
    assertNotNull(exportedFolder);

    assertEquals(2, exportedFolder.getSubFolders().size());

    TmsTestFolder resultSubFolder2 = exportedFolder.getSubFolders().stream()
        .filter(f -> f.getId().equals(secondSubFolderId))
        .findFirst()
        .orElse(null);

    assertNotNull(resultSubFolder2);
    assertNotNull(resultSubFolder2.getSubFolders());
    assertEquals(1, resultSubFolder2.getSubFolders().size());
    assertEquals(14L, resultSubFolder2.getSubFolders().getFirst().getId());
  }

  @Test
  void testResolveTargetFolderId_WithExistingFolderId() {
    // Arrange
    when(tmsTestFolderRepository.existsByIdAndProjectId(testFolderId, projectId))
        .thenReturn(true);

    // Act
    Long result = sut.resolveTargetFolderId(projectId, testFolderId, null);

    // Assert
    assertEquals(testFolderId, result);
    verify(tmsTestFolderRepository).existsByIdAndProjectId(testFolderId, projectId);
  }

  @Test
  void testResolveTargetFolderId_WithNonExistingFolderId() {
    // Arrange
    when(tmsTestFolderRepository.existsByIdAndProjectId(testFolderId, projectId))
        .thenReturn(false);

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.resolveTargetFolderId(projectId, testFolderId, null));

    assertTrue(exception.getMessage().contains(
        String.format("Test Folder with id: %d for project: %d", testFolderId, projectId)));

    verify(tmsTestFolderRepository).existsByIdAndProjectId(testFolderId, projectId);
  }

  @Test
  void testResolveTargetFolderId_WithNewFolder() {
    // Arrange
    NewTestFolderRQ newFolderRQ = NewTestFolderRQ.builder()
        .name("New Folder")
        .build();

    TmsTestFolder newFolder = new TmsTestFolder();
    newFolder.setId(testFolderId);

    when(tmsTestFolderMapper.convertFromName(projectId, "New Folder"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.save(newFolder))
        .thenReturn(newFolder);

    // Act
    Long result = sut.resolveTargetFolderId(projectId, null, newFolderRQ);

    // Assert
    assertEquals(testFolderId, result);
    verify(tmsTestFolderMapper).convertFromName(projectId, "New Folder");
    verify(tmsTestFolderRepository).save(newFolder);
  }

  @Test
  void testResolveTargetFolderId_WithNewFolderAndParent() {
    // Arrange
    Long parentFolderId = 5L;
    NewTestFolderRQ newFolderRQ = NewTestFolderRQ.builder()
        .name("New Folder")
        .parentTestFolderId(parentFolderId)
        .build();

    TmsTestFolder newFolder = new TmsTestFolder();
    newFolder.setId(testFolderId);

    when(tmsTestFolderMapper.convertFromName(projectId, "New Folder"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.existsByIdAndProjectId(parentFolderId, projectId))
        .thenReturn(true);
    when(tmsTestFolderMapper.convertFromId(parentFolderId))
        .thenReturn(parentTestFolder);
    when(tmsTestFolderRepository.save(newFolder))
        .thenReturn(newFolder);

    // Act
    Long result = sut.resolveTargetFolderId(projectId, null, newFolderRQ);

    // Assert
    assertEquals(testFolderId, result);
    verify(tmsTestFolderMapper).convertFromName(projectId, "New Folder");
    verify(tmsTestFolderRepository).existsByIdAndProjectId(parentFolderId, projectId);
    verify(tmsTestFolderMapper).convertFromId(parentFolderId);
    verify(tmsTestFolderRepository).save(newFolder);
  }

  @Test
  void testResolveTargetFolderId_WithBothIdAndName() {
    // Arrange
    NewTestFolderRQ newFolderRQ = NewTestFolderRQ.builder()
        .name("New Folder")
        .build();

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.resolveTargetFolderId(projectId, testFolderId, newFolderRQ));

    assertTrue(exception.getMessage().contains(
        "Either target folder id or target folder name should be set"));
  }

  @Test
  void testResolveTargetFolderId_WithEmptyFolderName() {
    // Arrange
    NewTestFolderRQ newFolderRQ = NewTestFolderRQ.builder()
        .build(); // no name set

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.resolveTargetFolderId(projectId, null, newFolderRQ));

    assertTrue(exception.getMessage().contains(
        "Either target folder id or target folder name should be set"));
  }

  @Test
  void testResolveTargetFolderId_WithBothNull() {
    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.resolveTargetFolderId(projectId, null, null));

    assertTrue(exception.getMessage().contains(
        "Either target folder id or target folder name must be provided"));
  }

  @Test
  void testGetEntityById_Success() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.of(testFolder));

    // Act
    TmsTestFolder result = sut.getEntityById(projectId, testFolderId);

    // Assert
    assertNotNull(result);
    assertEquals(testFolder.getId(), result.getId());
    assertEquals(testFolder.getName(), result.getName());

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
  }

  @Test
  void testGetEntityById_NotFound() {
    // Arrange
    when(tmsTestFolderRepository.findByIdAndProjectId(testFolderId, projectId))
        .thenReturn(Optional.empty());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.getEntityById(projectId, testFolderId));

    assertTrue(exception.getMessage().contains(
        String.format("Test Folder with id: %d for project: %d", testFolderId, projectId)));

    verify(tmsTestFolderRepository).findByIdAndProjectId(testFolderId, projectId);
  }

  // ==================== DUPLICATION TESTS ====================

  @Test
  void testDuplicateFolder_Success() {
    // Arrange
    TmsTestFolderRQ duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    TmsTestFolder duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setDescription(rootFolder.getDescription());
    duplicatedFolder.setProject(project);

    DuplicateTmsTestFolderRS expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .countOfTestCases(5L)
        .build();

    // Mock hierarchy loading
    List<Long> folderIds = Arrays.asList(rootFolderId, firstSubFolderId, secondSubFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Arrays.asList(rootFolder, firstSubfolder, secondSubfolder));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    // Called because no index specified in request
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(5);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    // Subfolders are duplicated under the new root folder
    when(tmsTestFolderRepository.findByIdAndProjectId(100L, projectId))
        .thenReturn(Optional.of(duplicatedFolder));
    var duplicatedFirstSubfolder = new TmsTestFolder();
    duplicatedFirstSubfolder.setId(101L);
    var duplicatedSecondSubfolder = new TmsTestFolder();
    duplicatedSecondSubfolder.setId(102L);
    when(tmsTestFolderMapper.duplicateTestFolder(eq(firstSubfolder), eq(duplicatedFolder)))
        .thenReturn(duplicatedFirstSubfolder);
    when(tmsTestFolderMapper.duplicateTestFolder(eq(secondSubfolder), eq(duplicatedFolder)))
        .thenReturn(duplicatedSecondSubfolder);

    // Mock test case duplication
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Arrays.asList(1L, 2L));
    var testCaseResult = BatchTestCaseOperationResultRS.builder()
        .totalCount(2)
        .successCount(2)
        .failureCount(0)
        .successTestCaseIds(Arrays.asList(10L, 11L))
        .errors(Collections.emptyList())
        .build();
    when(tmsTestCaseService.duplicateTestCases(eq(membershipDetails), eq(user), any(TmsTestFolder.class),
        anyList()))
        .thenReturn(testCaseResult);

    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(5L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(5L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(100L, result.getId());
    assertEquals("Duplicated Folder", result.getName());

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderMapper).duplicateTestFolder(eq(rootFolder), eq(null));
    // findMaxIndex should be called because no index was specified
    verify(tmsTestFolderRepository).findMaxIndex(projectId, null);
    verify(tmsTestFolderRepository).countTestCasesByFolderId(100L);
    verify(tmsTestFolderMapper).convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(5L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    );
  }

  @Test
  void testDuplicateFolder_WithSpecificIndex() {
    // Arrange
    var targetIndex = 3;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .index(targetIndex)
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setDescription(rootFolder.getDescription());
    duplicatedFolder.setProject(project);

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .countOfTestCases(0L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    when(tmsTestFolderRepository.findMaxIndex(eq(projectId), any())).thenReturn(10);
    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> {
          var folder = (TmsTestFolder) invocation.getArgument(0);
          // Verify that specific index was used
          assertEquals(targetIndex, folder.getIndex());
          return duplicatedFolder;
        });

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(100L, result.getId());

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, rootFolderId);
    verify(tmsTestFolderMapper).duplicateTestFolder(eq(rootFolder), eq(null));
    verify(tmsTestFolderRepository).shiftIndexes(projectId, null, targetIndex, 1);
    verify(tmsTestFolderRepository).save(any(TmsTestFolder.class));
  }

  @Test
  void testDuplicateFolder_WithSpecificIndexAndParent() {
    // Arrange
    var targetParentId = 50L;
    var targetIndex = 5;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(targetParentId)
        .index(targetIndex)
        .build();

    var targetParent = new TmsTestFolder();
    targetParent.setId(targetParentId);

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setParentTestFolder(targetParent);

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .parentFolderId(targetParentId)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock parent validation
    when(tmsTestFolderRepository.existsByIdAndProjectId(targetParentId, projectId))
        .thenReturn(true);
    when(tmsTestFolderRepository.findByIdAndProjectId(targetParentId, projectId))
        .thenReturn(Optional.of(targetParent));

    when(tmsTestFolderRepository.findMaxIndex(eq(projectId), any())).thenReturn(10);
    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(targetParent)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(),
        eq(targetParentId)))
        .thenReturn(false);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> {
          var folder = (TmsTestFolder) invocation.getArgument(0);
          // Verify that specific index was used
          assertEquals(targetIndex, folder.getIndex());
          return duplicatedFolder;
        });

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(targetParentId, result.getParentFolderId());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(targetParentId, projectId);
    verify(tmsTestFolderRepository).findByIdAndProjectId(targetParentId, projectId);
    verify(tmsTestFolderRepository).shiftIndexes(projectId, targetParentId, targetIndex, 1);
  }

  @Test
  void testDuplicateFolder_SubfoldersPreserveOrderWithDenseIndexes() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    // Setup source folder with subfolders that have specific indexes
    // Important: use ArrayList for subFolders as the service modifies this list
    rootFolder.setSubFolders(new ArrayList<>());

    var sourceSubFolder1 = new TmsTestFolder();
    sourceSubFolder1.setId(11L);
    sourceSubFolder1.setName("Sub Folder 1");
    sourceSubFolder1.setParentTestFolder(rootFolder);
    sourceSubFolder1.setSubFolders(new ArrayList<>());
    sourceSubFolder1.setIndex(2);

    var sourceSubFolder2 = new TmsTestFolder();
    sourceSubFolder2.setId(12L);
    sourceSubFolder2.setName("Sub Folder 2");
    sourceSubFolder2.setParentTestFolder(rootFolder);
    sourceSubFolder2.setSubFolders(new ArrayList<>());
    sourceSubFolder2.setIndex(5);

    var duplicatedRootFolder = new TmsTestFolder();
    duplicatedRootFolder.setId(100L);
    duplicatedRootFolder.setName("Duplicated Folder");
    duplicatedRootFolder.setSubFolders(new ArrayList<>());

    var duplicatedSubFolder1 = new TmsTestFolder();
    duplicatedSubFolder1.setId(101L);
    duplicatedSubFolder1.setSubFolders(new ArrayList<>());

    var duplicatedSubFolder2 = new TmsTestFolder();
    duplicatedSubFolder2.setId(102L);
    duplicatedSubFolder2.setSubFolders(new ArrayList<>());

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .countOfTestCases(0L)
        .build();

    // Mock hierarchy loading
    var folderIds = Arrays.asList(rootFolderId, 11L, 12L);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Arrays.asList(rootFolder, sourceSubFolder1, sourceSubFolder2));

    // Mock duplication for root folder
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedRootFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), eq("Duplicated Folder"), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(3);

    // Mock getEntityById for subfolders' parent
    when(tmsTestFolderRepository.findByIdAndProjectId(100L, projectId))
        .thenReturn(Optional.of(duplicatedRootFolder));

    // Mock duplication for subfolders
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceSubFolder1), eq(duplicatedRootFolder)))
        .thenReturn(duplicatedSubFolder1);
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceSubFolder2), eq(duplicatedRootFolder)))
        .thenReturn(duplicatedSubFolder2);

    // Capture saved folders to verify indexes
    var savedFolders = new ArrayList<TmsTestFolder>();
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> {
          var folder = (TmsTestFolder) invocation.getArgument(0);
          // Create a copy to capture the state at save time
          var savedCopy = new TmsTestFolder();
          savedCopy.setId(folder.getId());
          savedCopy.setName(folder.getName());
          savedCopy.setIndex(folder.getIndex());
          savedFolders.add(savedCopy);

          if ("Duplicated Folder".equals(folder.getName())) {
            return duplicatedRootFolder;
          } else if ("Sub Folder 1".equals(folder.getName())) {
            return duplicatedSubFolder1;
          } else if ("Sub Folder 2".equals(folder.getName())) {
            return duplicatedSubFolder2;
          }
          return folder;
        });

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedRootFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);

    // Verify subfolders keep their source order with dense indexes
    var subFolder1Saved = savedFolders.stream()
        .filter(f -> "Sub Folder 1".equals(f.getName()))
        .findFirst()
        .orElse(null);
    var subFolder2Saved = savedFolders.stream()
        .filter(f -> "Sub Folder 2".equals(f.getName()))
        .findFirst()
        .orElse(null);

    assertNotNull(subFolder1Saved, "Sub Folder 1 should have been saved");
    assertNotNull(subFolder2Saved, "Sub Folder 2 should have been saved");
    assertEquals(0, subFolder1Saved.getIndex(), "Sub Folder 1 (source index 2) should get index 0");
    assertEquals(1, subFolder2Saved.getIndex(), "Sub Folder 2 (source index 5) should get index 1");

    verify(tmsTestFolderRepository, times(3)).save(any(TmsTestFolder.class));
  }

  @Test
  void testDuplicateFolder_NestedSubfoldersKeepOriginalNames() {
    // Arrange
    var longName = "AbcdefghijAbcdefghijAbcdefghijAbcdefghijAbcdefgh";
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Folder A (1)")
        .build();

    rootFolder.setSubFolders(new ArrayList<>());

    var sourceSubFolder = new TmsTestFolder();
    sourceSubFolder.setId(11L);
    sourceSubFolder.setName(longName);
    sourceSubFolder.setParentTestFolder(rootFolder);
    sourceSubFolder.setSubFolders(new ArrayList<>());
    sourceSubFolder.setIndex(0);

    var sourceNestedFolder = new TmsTestFolder();
    sourceNestedFolder.setId(12L);
    sourceNestedFolder.setName("Nested Folder");
    sourceNestedFolder.setParentTestFolder(sourceSubFolder);
    sourceNestedFolder.setSubFolders(new ArrayList<>());
    sourceNestedFolder.setIndex(0);

    var duplicatedRootFolder = new TmsTestFolder();
    duplicatedRootFolder.setId(100L);
    var duplicatedSubFolder = new TmsTestFolder();
    duplicatedSubFolder.setId(101L);
    var duplicatedNestedFolder = new TmsTestFolder();
    duplicatedNestedFolder.setId(102L);

    var folderIds = Arrays.asList(rootFolderId, 11L, 12L);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Arrays.asList(rootFolder, sourceSubFolder, sourceNestedFolder));

    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedRootFolder);
    when(tmsTestFolderRepository.findByIdAndProjectId(100L, projectId))
        .thenReturn(Optional.of(duplicatedRootFolder));
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceSubFolder), eq(duplicatedRootFolder)))
        .thenReturn(duplicatedSubFolder);
    when(tmsTestFolderRepository.findByIdAndProjectId(101L, projectId))
        .thenReturn(Optional.of(duplicatedSubFolder));
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceNestedFolder), eq(duplicatedSubFolder)))
        .thenReturn(duplicatedNestedFolder);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());

    // Act
    sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert - only the top-level copy gets the requested name
    assertEquals("Folder A (1)", duplicatedRootFolder.getName());
    assertEquals(longName, duplicatedSubFolder.getName());
    assertEquals(48, duplicatedSubFolder.getName().length());
    assertEquals("Nested Folder", duplicatedNestedFolder.getName());
    assertEquals(List.of(duplicatedSubFolder), duplicatedRootFolder.getSubFolders());
    assertEquals(List.of(duplicatedNestedFolder), duplicatedSubFolder.getSubFolders());
  }

  @Test
  void testDuplicateFolder_SiblingsWithTheSameNameKeepTheExactName() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Folder A (1)")
        .build();

    rootFolder.setSubFolders(new ArrayList<>());

    var sourceSibling1 = new TmsTestFolder();
    sourceSibling1.setId(11L);
    sourceSibling1.setName("Same");
    sourceSibling1.setParentTestFolder(rootFolder);
    sourceSibling1.setSubFolders(new ArrayList<>());
    sourceSibling1.setIndex(0);

    var sourceSibling2 = new TmsTestFolder();
    sourceSibling2.setId(12L);
    sourceSibling2.setName("Same");
    sourceSibling2.setParentTestFolder(rootFolder);
    sourceSibling2.setSubFolders(new ArrayList<>());
    sourceSibling2.setIndex(1);

    var duplicatedRootFolder = new TmsTestFolder();
    duplicatedRootFolder.setId(100L);
    var duplicatedSibling1 = new TmsTestFolder();
    duplicatedSibling1.setId(101L);
    var duplicatedSibling2 = new TmsTestFolder();
    duplicatedSibling2.setId(102L);

    var folderIds = Arrays.asList(rootFolderId, 11L, 12L);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Arrays.asList(rootFolder, sourceSibling1, sourceSibling2));

    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedRootFolder);
    when(tmsTestFolderRepository.findByIdAndProjectId(100L, projectId))
        .thenReturn(Optional.of(duplicatedRootFolder));
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceSibling1), eq(duplicatedRootFolder)))
        .thenReturn(duplicatedSibling1);
    when(tmsTestFolderMapper.duplicateTestFolder(eq(sourceSibling2), eq(duplicatedRootFolder)))
        .thenReturn(duplicatedSibling2);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());

    // Act
    sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert - the copies are not renamed to "Same" and "Same-1"
    assertEquals("Same", duplicatedSibling1.getName());
    assertEquals("Same", duplicatedSibling2.getName());
    verify(tmsTestFolderRepository, never())
        .existsByNameAndTestFolder(eq(projectId), anyString(), eq(100L));
  }

  @Test
  void testDuplicateFolder_WithExistingParentId() {
    // Arrange
    var targetParentId = 50L;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(targetParentId)
        .build();

    var targetParent = new TmsTestFolder();
    targetParent.setId(targetParentId);

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setParentTestFolder(targetParent);

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .parentFolderId(targetParentId)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock parent validation
    when(tmsTestFolderRepository.existsByIdAndProjectId(targetParentId, projectId))
        .thenReturn(true);
    when(tmsTestFolderRepository.findByIdAndProjectId(targetParentId, projectId))
        .thenReturn(Optional.of(targetParent));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(targetParent)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(),
        eq(targetParentId)))
        .thenReturn(false);
    // Called because no index specified in request
    when(tmsTestFolderRepository.findMaxIndex(projectId, targetParentId)).thenReturn(3);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(targetParentId, result.getParentFolderId());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(targetParentId, projectId);
    verify(tmsTestFolderRepository).findByIdAndProjectId(targetParentId, projectId);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, targetParentId);
  }

  @Test
  void testDuplicateFolder_WithNewParentFolder() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent")
            .build())
        .build();

    var newParent = new TmsTestFolder();
    newParent.setId(200L);
    newParent.setName("New Parent");

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setParentTestFolder(newParent);

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .parentFolderId(200L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock parent creation
    when(tmsTestFolderMapper.convertFromName(eq(projectId), eq("New Parent")))
        .thenReturn(newParent);
    // First call for new parent, second call for duplicated folder
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(2);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 200L)).thenReturn(1);
    when(tmsTestFolderRepository.save(newParent)).thenReturn(newParent);
    when(tmsTestFolderRepository.findByIdAndProjectId(200L, projectId))
        .thenReturn(Optional.of(newParent));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(newParent)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(200L)))
        .thenReturn(false);
    when(tmsTestFolderRepository.save(duplicatedFolder))
        .thenReturn(duplicatedFolder);

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(200L, result.getParentFolderId());

    verify(tmsTestFolderMapper).convertFromName(eq(projectId), eq("New Parent"));
    verify(tmsTestFolderRepository, times(2)).findMaxIndex(eq(projectId), any());
    verify(tmsTestFolderRepository).save(newParent);
  }

  @Test
  void testDuplicateFolder_WithNewParentFolderAndGrandparent() {
    // Arrange
    var grandparentId = 50L;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent")
            .parentTestFolderId(grandparentId)
            .build())
        .build();

    var grandparent = new TmsTestFolder();
    grandparent.setId(grandparentId);

    var newParent = new TmsTestFolder();
    newParent.setId(200L);
    newParent.setName("New Parent");

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");
    duplicatedFolder.setParentTestFolder(newParent);

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .parentFolderId(200L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock parent creation with grandparent
    when(tmsTestFolderRepository.existsByIdAndProjectId(grandparentId, projectId))
        .thenReturn(true);
    when(tmsTestFolderMapper.convertFromName(eq(projectId), eq("New Parent")))
        .thenReturn(newParent);
    when(tmsTestFolderMapper.convertFromId(grandparentId))
        .thenReturn(grandparent);
    when(tmsTestFolderRepository.findMaxIndex(projectId, grandparentId)).thenReturn(4);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 200L)).thenReturn(0);
    when(tmsTestFolderRepository.save(newParent)).thenReturn(newParent);
    when(tmsTestFolderRepository.findByIdAndProjectId(200L, projectId))
        .thenReturn(Optional.of(newParent));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(newParent)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(200L)))
        .thenReturn(false);
    when(tmsTestFolderRepository.save(duplicatedFolder))
        .thenReturn(duplicatedFolder);

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(200L, result.getParentFolderId());

    verify(tmsTestFolderRepository).existsByIdAndProjectId(grandparentId, projectId);
    verify(tmsTestFolderMapper).convertFromName(eq(projectId), eq("New Parent"));
    verify(tmsTestFolderMapper).convertFromId(grandparentId);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, grandparentId);
    verify(tmsTestFolderRepository).save(newParent);
  }

  @Test
  void testDuplicateFolder_WithNonExistentParentId() {
    // Arrange
    var nonExistentParentId = 999L;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(nonExistentParentId)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    when(tmsTestFolderRepository.existsByIdAndProjectId(nonExistentParentId, projectId))
        .thenReturn(false);

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ));

    assertTrue(exception.getMessage().contains(
        String.format("Test Folder with id: %d for project: %d", nonExistentParentId, projectId)));

    verify(tmsTestFolderRepository).existsByIdAndProjectId(nonExistentParentId, projectId);
  }

  @Test
  void testDuplicateFolder_WithNewParentFolderHavingNonExistentGrandparent() {
    // Arrange
    var nonExistentGrandparentId = 999L;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolder(NewTestFolderRQ.builder()
            .name("New Parent")
            .parentTestFolderId(nonExistentGrandparentId)
            .build())
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    when(tmsTestFolderRepository.existsByIdAndProjectId(nonExistentGrandparentId, projectId))
        .thenReturn(false);

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ));

    assertTrue(exception.getMessage().contains(
        String.format("Test Folder with id: %d for project: %d", nonExistentGrandparentId,
            projectId)));

    verify(tmsTestFolderRepository).existsByIdAndProjectId(nonExistentGrandparentId, projectId);
  }

  @Test
  void testDuplicateFolder_WithBothParentOptions() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolderId(50L)
        .parentTestFolder(NewTestFolderRQ.builder().name("New Parent").build())
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ));

    assertTrue(exception.getMessage().contains(
        "Either parent folder id or parent folder name should be set"));
  }

  @Test
  void testDuplicateFolder_WithParentFolderButNoName() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .parentTestFolder(NewTestFolderRQ.builder().build()) // no name
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ));

    assertTrue(exception.getMessage().contains(
        "Either parent folder id or parent folder name should be set"));
  }

  @Test
  void testDuplicateFolder_SourceFolderNotFound() {
    // Arrange
    var nonExistentFolderId = 999L;
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, nonExistentFolderId))
        .thenReturn(Collections.emptyList());

    // Act & Assert
    var exception = assertThrows(ReportPortalException.class, () ->
        sut.duplicateFolder(membershipDetails, user, nonExistentFolderId, duplicateRQ));

    assertTrue(exception.getMessage().contains(
        String.format("'Test Folder with id: %d for project: %d'", nonExistentFolderId,
            projectId)));

    verify(tmsTestFolderRepository).findAllFolderIdsInHierarchy(projectId, nonExistentFolderId);
  }

  @Test
  void testDuplicateFolder_WithNameConflict_GeneratesUniqueName() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Existing Folder")
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Existing Folder-1");

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Existing Folder-1")
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock name conflict
    when(tmsTestFolderRepository.existsByNameAndTestFolder(projectId, "Existing Folder", null))
        .thenReturn(true);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(projectId, "Existing Folder-1", null))
        .thenReturn(false);

    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(3);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());
    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals("Existing Folder-1", result.getName());

    verify(tmsTestFolderRepository).existsByNameAndTestFolder(projectId, "Existing Folder", null);
    verify(tmsTestFolderRepository).existsByNameAndTestFolder(projectId, "Existing Folder-1",
        null);
  }

  @Test
  void testDuplicateFolder_WithTestCases_DuplicatesAndMovesToNewFolder() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");

    var testCaseIds = Arrays.asList(1L, 2L, 3L);
    var testCaseResult = BatchTestCaseOperationResultRS.builder()
        .totalCount(3)
        .successCount(3)
        .failureCount(0)
        .successTestCaseIds(Arrays.asList(10L, 11L, 12L))
        .errors(Collections.emptyList())
        .build();

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .countOfTestCases(3L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(2);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    // Mock test case duplication - now passes entities instead of IDs
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(rootFolderId))
        .thenReturn(testCaseIds);
    when(tmsTestCaseService.duplicateTestCases(membershipDetails, user, duplicatedFolder, testCaseIds))
        .thenReturn(testCaseResult);

    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(3L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(3L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(3L, result.getCountOfTestCases());

    verify(tmsTestFolderRepository).findTestCaseIdsByFolderId(rootFolderId);
    verify(tmsTestCaseService).duplicateTestCases(membershipDetails, user, duplicatedFolder, testCaseIds);
    // Note: updateTestCaseFolder is no longer called, it's handled inside duplicateTestCases
    verify(tmsTestFolderRepository, never()).updateTestCaseFolder(anyList(), anyLong());
  }

  @Test
  void testDuplicateFolder_WithTestCaseDuplicationFailure_RecordsErrors() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");

    var testCaseIds = Arrays.asList(1L, 2L);
    var testCaseResult = BatchTestCaseOperationResultRS.builder()
        .totalCount(2)
        .successCount(1)
        .failureCount(1)
        .successTestCaseIds(List.of(10L))
        .errors(List.of(new com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationError(
            2L, "Failed to duplicate test case")))
        .build();

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Folder")
        .countOfTestCases(1L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(1);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    // Mock test case duplication with partial failure
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(rootFolderId))
        .thenReturn(testCaseIds);
    when(tmsTestCaseService.duplicateTestCases(membershipDetails, user, duplicatedFolder, testCaseIds))
        .thenReturn(testCaseResult);

    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(1L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(1L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);

    verify(tmsTestCaseService).duplicateTestCases(membershipDetails, user, duplicatedFolder, testCaseIds);
  }

  @Test
  void testDuplicateFolder_WithTestCaseDuplicationException_FailsWholeRequest() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Folder")
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Folder");

    var testCaseIds = Arrays.asList(1L, 2L);

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(0);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    // Mock test case duplication with exception
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(rootFolderId))
        .thenReturn(testCaseIds);
    var failure = new RuntimeException("Test case duplication failed");
    when(tmsTestCaseService.duplicateTestCases(membershipDetails, user, duplicatedFolder, testCaseIds))
        .thenThrow(failure);

    // Act & Assert: the original exception propagates (no conversion to 400, no partial result)
    var thrown = assertThrows(RuntimeException.class,
        () -> sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ));
    assertSame(failure, thrown);
    verify(tmsTestFolderMapper, never()).convertToDuplicateTmsTestFolderRS(any(), any(), any(),
        any());
  }

  @Test
  void testDuplicateFolder_NoTestCases_Success() {
    // Arrange
    var duplicateRQ = TmsTestFolderRQ.builder()
        .name("Duplicated Empty Folder")
        .build();

    var duplicatedFolder = new TmsTestFolder();
    duplicatedFolder.setId(100L);
    duplicatedFolder.setName("Duplicated Empty Folder");

    var expectedResponse = DuplicateTmsTestFolderRS.builder()
        .id(100L)
        .name("Duplicated Empty Folder")
        .countOfTestCases(0L)
        .build();

    // Mock hierarchy loading
    var folderIds = Collections.singletonList(rootFolderId);
    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, rootFolderId))
        .thenReturn(folderIds);
    when(tmsTestFolderRepository.findAllById(folderIds))
        .thenReturn(Collections.singletonList(rootFolder));

    // Mock duplication
    when(tmsTestFolderMapper.duplicateTestFolder(eq(rootFolder), eq(null)))
        .thenReturn(duplicatedFolder);
    when(tmsTestFolderRepository.existsByNameAndTestFolder(eq(projectId), anyString(), eq(null)))
        .thenReturn(false);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(null);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(duplicatedFolder);

    // Mock no test cases
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(rootFolderId))
        .thenReturn(Collections.emptyList());

    when(tmsTestFolderRepository.countTestCasesByFolderId(100L)).thenReturn(0L);
    when(tmsTestFolderMapper.convertToDuplicateTmsTestFolderRS(
        eq(duplicatedFolder),
        eq(0L),
        any(FolderDuplicationStatistics.class),
        any(TestCaseDuplicationStatistics.class)
    )).thenReturn(expectedResponse);

    // Act
    var result = sut.duplicateFolder(membershipDetails, user, rootFolderId, duplicateRQ);

    // Assert
    assertNotNull(result);
    assertEquals(0L, result.getCountOfTestCases());

    verify(tmsTestFolderRepository).findTestCaseIdsByFolderId(rootFolderId);
    verify(tmsTestCaseService, never()).duplicateTestCases(any(), any(), any(TmsTestFolder.class),
        anyList());
  }

  // ==================== TEST PLAN FOLDER RETRIEVAL TESTS ====================

  @Test
  void testGetFoldersByTestPlanId_Success() {
    // Arrange
    Long testPlanId = 15L;
    TmsTestFolderWithCountOfTestCases folder1 = new TmsTestFolderWithCountOfTestCases(testFolder,
        2L);
    TmsTestFolderWithCountOfTestCases folder2 = new TmsTestFolderWithCountOfTestCases(
        parentTestFolder, 1L);

    org.springframework.data.domain.Page<TmsTestFolderWithCountOfTestCases> folderPage =
        new PageImpl<>(Arrays.asList(folder1, folder2), pageable, 2);

    Page<TmsTestFolderRS> folderRSPage = new Page<>(
        Arrays.asList(testFolderRS, testFolderRS),
        10L, 0L, 2L
    );

    when(tmsTestFolderRepository.findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, pageable))
        .thenReturn(folderPage);
    when(tmsTestFolderMapper.convert(folderPage))
        .thenReturn(folderRSPage);

    // Act
    Page<TmsTestFolderRS> result = sut.getFoldersByTestPlanId(projectId, testPlanId, pageable);

    // Assert
    assertNotNull(result);
    assertEquals(2, result.getContent().size());

    verify(tmsTestFolderRepository).findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, pageable);
    verify(tmsTestFolderMapper).convert(folderPage);
  }

  @Test
  void testGetFoldersByTestPlanId_EmptyPage() {
    // Arrange
    Long testPlanId = 15L;
    org.springframework.data.domain.Page<TmsTestFolderWithCountOfTestCases> emptyPage =
        new PageImpl<>(Collections.emptyList(), pageable, 0);

    Page<TmsTestFolderRS> emptyRSPage = new Page<>(
        Collections.emptyList(), 10L, 0L, 0L
    );

    when(tmsTestFolderRepository.findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, pageable))
        .thenReturn(emptyPage);
    when(tmsTestFolderMapper.convert(emptyPage))
        .thenReturn(emptyRSPage);

    // Act
    Page<TmsTestFolderRS> result = sut.getFoldersByTestPlanId(projectId, testPlanId, pageable);

    // Assert
    assertNotNull(result);
    assertEquals(0, result.getContent().size());

    verify(tmsTestFolderRepository).findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, pageable);
    verify(tmsTestFolderMapper).convert(emptyPage);
  }

  @Test
  void testGetFoldersByTestPlanId_WithMultiplePages() {
    // Arrange
    Long testPlanId = 20L;
    Pageable secondPage = PageRequest.of(1, 10);

    TmsTestFolderWithCountOfTestCases folder1 = new TmsTestFolderWithCountOfTestCases(testFolder,
        5L);

    org.springframework.data.domain.Page<TmsTestFolderWithCountOfTestCases> folderPage =
        new PageImpl<>(Collections.singletonList(folder1), secondPage, 15);

    Page<TmsTestFolderRS> folderRSPage = new Page<>(
        Collections.singletonList(testFolderRS),
        10L, 1L, 15L
    );

    when(tmsTestFolderRepository.findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, secondPage))
        .thenReturn(folderPage);
    when(tmsTestFolderMapper.convert(folderPage))
        .thenReturn(folderRSPage);

    // Act
    Page<TmsTestFolderRS> result = sut.getFoldersByTestPlanId(projectId, testPlanId, secondPage);

    // Assert
    assertNotNull(result);
    assertEquals(1, result.getContent().size());
    assertEquals(1L, result.getPage().getNumber());
    assertEquals(15L, result.getPage().getTotalElements());

    verify(tmsTestFolderRepository).findAllByProjectIdAndTestPlanIdWithCountOfTestCases(
        projectId, testPlanId, secondPage);
    verify(tmsTestFolderMapper).convert(folderPage);
  }

  @Test
  void testResolveFolderPath_WithEmptyPath_ShouldReturnParentFolderId() {
    // Given
    var parentFolderId = 5L;
    List<String> emptyPath = Collections.emptyList();

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, emptyPath);

    // Then
    assertEquals(parentFolderId, result);
    verify(tmsTestFolderRepository, never()).findByProjectIdAndParentIdAndName(
        anyLong(), any(), anyString());
  }

  @Test
  void testResolveFolderPath_WithNullPath_ShouldReturnParentFolderId() {
    // Given
    var parentFolderId = 5L;

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, null);

    // Then
    assertEquals(parentFolderId, result);
    verify(tmsTestFolderRepository, never()).findByProjectIdAndParentIdAndName(
        anyLong(), any(), anyString());
  }

  @Test
  void testResolveFolderPath_WithExistingFolder_ShouldReturnExistingFolderId() {
    // Given
    var parentFolderId = 5L;
    var pathHierarchy = List.of("ExistingFolder");

    var existingFolder = new TmsTestFolder();
    existingFolder.setId(10L);
    existingFolder.setName("ExistingFolder");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "ExistingFolder"))
        .thenReturn(Optional.of(existingFolder));

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, pathHierarchy);

    // Then
    assertEquals(10L, result);
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "ExistingFolder");
    verify(tmsTestFolderRepository, never()).save(any(TmsTestFolder.class));
  }

  @Test
  void testResolveFolderPath_WithNonExistingFolder_ShouldCreateAndReturnNewFolderId() {
    // Given
    var parentFolderId = 5L;
    var pathHierarchy = List.of("NewFolder");

    var newFolder = new TmsTestFolder();
    newFolder.setId(20L);
    newFolder.setName("NewFolder");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "NewFolder"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "NewFolder"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, parentFolderId)).thenReturn(3);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(newFolder);

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, pathHierarchy);

    // Then
    assertEquals(20L, result);
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "NewFolder");
    verify(tmsTestFolderMapper).convertFromName(projectId, "NewFolder");
    verify(tmsTestFolderRepository).findMaxIndex(projectId, parentFolderId);
    verify(tmsTestFolderRepository).save(any(TmsTestFolder.class));
  }

  @Test
  void testResolveFolderPath_WithNullParentFolderId_ShouldResolveFromRoot() {
    // Given
    var pathHierarchy = List.of("RootFolder");

    var rootFolder = new TmsTestFolder();
    rootFolder.setId(10L);
    rootFolder.setName("RootFolder");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "RootFolder"))
        .thenReturn(Optional.of(rootFolder));

    // When
    var result = sut.resolveFolderPath(projectId, null, pathHierarchy);

    // Then
    assertEquals(10L, result);
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(projectId, null, "RootFolder");
  }

  @Test
  void testResolveFolderPath_WithMultiLevelPath_ShouldResolveAllLevels() {
    // Given
    var pathHierarchy = List.of("Level1", "Level2", "Level3");

    var level1Folder = new TmsTestFolder();
    level1Folder.setId(10L);
    level1Folder.setName("Level1");

    var level2Folder = new TmsTestFolder();
    level2Folder.setId(20L);
    level2Folder.setName("Level2");

    var level3Folder = new TmsTestFolder();
    level3Folder.setId(30L);
    level3Folder.setName("Level3");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Level1"))
        .thenReturn(Optional.of(level1Folder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "Level2"))
        .thenReturn(Optional.of(level2Folder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 20L, "Level3"))
        .thenReturn(Optional.of(level3Folder));

    // When
    var result = sut.resolveFolderPath(projectId, null, pathHierarchy);

    // Then
    assertEquals(30L, result);
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(projectId, null, "Level1");
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(projectId, 10L, "Level2");
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(projectId, 20L, "Level3");
  }

  @Test
  void testResolveFolderPath_WithMixedExistingAndNew_ShouldCreateOnlyMissing() {
    // Given
    var parentFolderId = 5L;
    var pathHierarchy = List.of("Existing", "New");

    var existingFolder = new TmsTestFolder();
    existingFolder.setId(10L);
    existingFolder.setName("Existing");

    var newFolder = new TmsTestFolder();
    newFolder.setId(20L);
    newFolder.setName("New");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "Existing"))
        .thenReturn(Optional.of(existingFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "New"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "New"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 10L)).thenReturn(2);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(newFolder);

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, pathHierarchy);

    // Then
    assertEquals(20L, result);
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "Existing");
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(projectId, 10L, "New");
    verify(tmsTestFolderMapper).convertFromName(projectId, "New");
    verify(tmsTestFolderRepository).findMaxIndex(projectId, 10L);
    verify(tmsTestFolderRepository, times(1)).save(any(TmsTestFolder.class));
  }

  @Test
  void testResolveFolderPath_WithNewFolderUnderParent_ShouldSetParentFolder() {
    // Given
    var parentFolderId = 5L;
    var pathHierarchy = List.of("NewChild");

    var newFolder = new TmsTestFolder();
    newFolder.setId(20L);
    newFolder.setName("NewChild");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "NewChild"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "NewChild"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, parentFolderId)).thenReturn(1);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> {
          var folder = (TmsTestFolder) invocation.getArgument(0);
          // Verify parent folder was set
          assertNotNull(folder.getParentTestFolder());
          assertEquals(parentFolderId, folder.getParentTestFolder().getId());
          assertEquals(2, folder.getIndex());
          return newFolder;
        });

    // When
    var result = sut.resolveFolderPath(projectId, parentFolderId, pathHierarchy);

    // Then
    assertEquals(20L, result);
    verify(tmsTestFolderRepository).findMaxIndex(projectId, parentFolderId);
    verify(tmsTestFolderRepository).save(any(TmsTestFolder.class));
  }

  @Test
  void testResolveFolderPathsBatch_WithEmptyList_ShouldReturnEmptyMap() {
    // Given
    var parentFolderId = 5L;
    List<List<String>> emptyPaths = Collections.emptyList();

    // When
    var result = sut.resolveFolderPathsBatch(projectId, parentFolderId, emptyPaths);

    // Then
    assertTrue(result.isEmpty());
    verify(tmsTestFolderRepository, never()).findByProjectIdAndParentIdAndName(
        anyLong(), any(), anyString());
  }

  @Test
  void testResolveFolderPathsBatch_WithSinglePath_ShouldResolvePath() {
    // Given
    List<List<String>> paths = List.of(List.of("Folder1"));

    var folder = new TmsTestFolder();
    folder.setId(10L);
    folder.setName("Folder1");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Folder1"))
        .thenReturn(Optional.of(folder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(1, result.size());
    assertEquals(10L, result.get("Folder1"));
  }

  @Test
  void testResolveFolderPathsBatch_WithMultiplePaths_ShouldResolveAll() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Folder1"),
        List.of("Folder2")
    );

    var folder1 = new TmsTestFolder();
    folder1.setId(10L);
    folder1.setName("Folder1");

    var folder2 = new TmsTestFolder();
    folder2.setId(20L);
    folder2.setName("Folder2");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Folder1"))
        .thenReturn(Optional.of(folder1));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Folder2"))
        .thenReturn(Optional.of(folder2));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(2, result.size());
    assertEquals(10L, result.get("Folder1"));
    assertEquals(20L, result.get("Folder2"));
  }

  @Test
  void testResolveFolderPathsBatch_WithNestedPaths_ShouldResolveHierarchy() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Parent", "Child")
    );

    var parentFolder = new TmsTestFolder();
    parentFolder.setId(10L);
    parentFolder.setName("Parent");

    var childFolder = new TmsTestFolder();
    childFolder.setId(20L);
    childFolder.setName("Child");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Parent"))
        .thenReturn(Optional.of(parentFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "Child"))
        .thenReturn(Optional.of(childFolder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(2, result.size());
    assertEquals(10L, result.get("Parent"));
    assertEquals(20L, result.get("Parent/Child"));
  }

  @Test
  void testResolveFolderPathsBatch_WithDuplicatePaths_ShouldResolveOnce() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Folder1"),
        List.of("Folder1"),
        List.of("Folder1")
    );

    var folder = new TmsTestFolder();
    folder.setId(10L);
    folder.setName("Folder1");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Folder1"))
        .thenReturn(Optional.of(folder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(1, result.size());
    assertEquals(10L, result.get("Folder1"));
    // Should only be called once due to caching
    verify(tmsTestFolderRepository, times(1)).findByProjectIdAndParentIdAndName(
        projectId, null, "Folder1");
  }

  @Test
  void testResolveFolderPathsBatch_WithSharedParentPaths_ShouldReuseParent() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Parent", "Child1"),
        List.of("Parent", "Child2")
    );

    var parentFolder = new TmsTestFolder();
    parentFolder.setId(10L);
    parentFolder.setName("Parent");

    var child1Folder = new TmsTestFolder();
    child1Folder.setId(20L);
    child1Folder.setName("Child1");

    var child2Folder = new TmsTestFolder();
    child2Folder.setId(30L);
    child2Folder.setName("Child2");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Parent"))
        .thenReturn(Optional.of(parentFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "Child1"))
        .thenReturn(Optional.of(child1Folder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "Child2"))
        .thenReturn(Optional.of(child2Folder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(3, result.size());
    assertEquals(10L, result.get("Parent"));
    assertEquals(20L, result.get("Parent/Child1"));
    assertEquals(30L, result.get("Parent/Child2"));
    // Parent should only be resolved once due to caching
    verify(tmsTestFolderRepository, times(1)).findByProjectIdAndParentIdAndName(
        projectId, null, "Parent");
  }

  @Test
  void testResolveFolderPathsBatch_WithEmptyPathInList_ShouldSkipEmpty() {
    // Given
    List<List<String>> paths = List.of(
        Collections.emptyList(),
        List.of("Folder1")
    );

    var folder = new TmsTestFolder();
    folder.setId(10L);
    folder.setName("Folder1");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Folder1"))
        .thenReturn(Optional.of(folder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(1, result.size());
    assertEquals(10L, result.get("Folder1"));
  }

  @Test
  void testResolveFolderPathsBatch_WithNewFolders_ShouldCreateAll() {
    // Given
    List<List<String>> paths = List.of(List.of("NewFolder"));

    var newFolder = new TmsTestFolder();
    newFolder.setId(10L);
    newFolder.setName("NewFolder");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "NewFolder"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "NewFolder"))
        .thenReturn(newFolder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, null)).thenReturn(2);
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenReturn(newFolder);

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(1, result.size());
    assertEquals(10L, result.get("NewFolder"));
    verify(tmsTestFolderMapper).convertFromName(projectId, "NewFolder");
    verify(tmsTestFolderRepository).findMaxIndex(projectId, null);
    verify(tmsTestFolderRepository).save(any(TmsTestFolder.class));
  }

  @Test
  void testResolveFolderPathsBatch_WithParentFolderId_ShouldUseAsBase() {
    // Given
    var parentFolderId = 5L;
    List<List<String>> paths = List.of(List.of("SubFolder"));

    var subFolder = new TmsTestFolder();
    subFolder.setId(10L);
    subFolder.setName("SubFolder");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "SubFolder"))
        .thenReturn(Optional.of(subFolder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, parentFolderId, paths);

    // Then
    assertEquals(1, result.size());
    assertEquals(10L, result.get("SubFolder"));
    verify(tmsTestFolderRepository).findByProjectIdAndParentIdAndName(
        projectId, parentFolderId, "SubFolder");
  }

  @Test
  void testResolveFolderPathsBatch_WithDeepHierarchy_ShouldResolveAllLevels() {
    // Given
    List<List<String>> paths = List.of(
        List.of("A", "B", "C", "D")
    );

    var folderA = new TmsTestFolder();
    folderA.setId(1L);
    folderA.setName("A");

    var folderB = new TmsTestFolder();
    folderB.setId(2L);
    folderB.setName("B");

    var folderC = new TmsTestFolder();
    folderC.setId(3L);
    folderC.setName("C");

    var folderD = new TmsTestFolder();
    folderD.setId(4L);
    folderD.setName("D");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "A"))
        .thenReturn(Optional.of(folderA));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 1L, "B"))
        .thenReturn(Optional.of(folderB));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 2L, "C"))
        .thenReturn(Optional.of(folderC));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 3L, "D"))
        .thenReturn(Optional.of(folderD));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(4, result.size());
    assertEquals(1L, result.get("A"));
    assertEquals(2L, result.get("A/B"));
    assertEquals(3L, result.get("A/B/C"));
    assertEquals(4L, result.get("A/B/C/D"));
  }

  @Test
  void testResolveFolderPathsBatch_WithMixedExistingAndNewInHierarchy_ShouldHandleCorrectly() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Existing", "New1", "New2")
    );

    var existingFolder = new TmsTestFolder();
    existingFolder.setId(10L);
    existingFolder.setName("Existing");

    var new1Folder = new TmsTestFolder();
    new1Folder.setId(20L);
    new1Folder.setName("New1");

    var new2Folder = new TmsTestFolder();
    new2Folder.setId(30L);
    new2Folder.setName("New2");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Existing"))
        .thenReturn(Optional.of(existingFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 10L, "New1"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "New1"))
        .thenReturn(new1Folder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 10L)).thenReturn(3);

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 20L, "New2"))
        .thenReturn(Optional.empty());
    when(tmsTestFolderMapper.convertFromName(projectId, "New2"))
        .thenReturn(new2Folder);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 20L)).thenReturn(null);

    // Use thenAnswer to handle different folders being saved
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class)))
        .thenAnswer(invocation -> {
          TmsTestFolder folder = invocation.getArgument(0);
          if ("New1".equals(folder.getName())) {
            return new1Folder;
          }
          if ("New2".equals(folder.getName())) {
            return new2Folder;
          }
          return folder;
        });

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(3, result.size());
    assertEquals(10L, result.get("Existing"));
    assertEquals(20L, result.get("Existing/New1"));
    assertEquals(30L, result.get("Existing/New1/New2"));

    // Verify save was called twice (for New1 and New2)
    verify(tmsTestFolderRepository, times(2)).save(any(TmsTestFolder.class));
    verify(tmsTestFolderRepository, times(2)).findMaxIndex(anyLong(), any());
  }

  @Test
  void testResolveFolderPathsBatch_WithOverlappingPaths_ShouldCacheIntermediate() {
    // Given
    List<List<String>> paths = List.of(
        List.of("Root", "Sub1"),
        List.of("Root", "Sub1", "Deep"),
        List.of("Root", "Sub2")
    );

    var rootFolder = new TmsTestFolder();
    rootFolder.setId(1L);
    rootFolder.setName("Root");

    var sub1Folder = new TmsTestFolder();
    sub1Folder.setId(2L);
    sub1Folder.setName("Sub1");

    var deepFolder = new TmsTestFolder();
    deepFolder.setId(3L);
    deepFolder.setName("Deep");

    var sub2Folder = new TmsTestFolder();
    sub2Folder.setId(4L);
    sub2Folder.setName("Sub2");

    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, null, "Root"))
        .thenReturn(Optional.of(rootFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 1L, "Sub1"))
        .thenReturn(Optional.of(sub1Folder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 2L, "Deep"))
        .thenReturn(Optional.of(deepFolder));
    when(tmsTestFolderRepository.findByProjectIdAndParentIdAndName(projectId, 1L, "Sub2"))
        .thenReturn(Optional.of(sub2Folder));

    // When
    var result = sut.resolveFolderPathsBatch(projectId, null, paths);

    // Then
    assertEquals(4, result.size());
    assertEquals(1L, result.get("Root"));
    assertEquals(2L, result.get("Root/Sub1"));
    assertEquals(3L, result.get("Root/Sub1/Deep"));
    assertEquals(4L, result.get("Root/Sub2"));

    // Root should be queried only once due to caching
    verify(tmsTestFolderRepository, times(1)).findByProjectIdAndParentIdAndName(
        projectId, null, "Root");
    // Sub1 should be queried only once
    verify(tmsTestFolderRepository, times(1)).findByProjectIdAndParentIdAndName(
        projectId, 1L, "Sub1");
  }

  @Test
  void duplicateFolder_WithOutOfRangeIndex_ClampsAndShiftsSiblings() {
    var source = new TmsTestFolder();
    source.setId(testFolderId);
    source.setName("Source");
    source.setSubFolders(new ArrayList<>());
    var copy = new TmsTestFolder();
    copy.setId(99L);
    copy.setSubFolders(new ArrayList<>());
    var request = TmsTestFolderRQ.builder().name("Copy").parentTestFolderId(3L).index(10000)
        .build();

    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, testFolderId))
        .thenReturn(List.of(testFolderId));
    when(tmsTestFolderRepository.findAllById(List.of(testFolderId))).thenReturn(List.of(source));
    when(tmsTestFolderRepository.existsByIdAndProjectId(3L, projectId)).thenReturn(true);
    when(tmsTestFolderRepository.findMaxIndex(projectId, 3L)).thenReturn(4);
    when(tmsTestFolderRepository.findByIdAndProjectId(3L, projectId))
        .thenReturn(Optional.of(parentTestFolder));
    when(tmsTestFolderMapper.duplicateTestFolder(any(), any())).thenReturn(copy);
    when(tmsTestFolderRepository.save(copy)).thenReturn(copy);

    sut.duplicateFolder(membershipDetails, user, testFolderId, request);

    verify(tmsTestFolderRepository).shiftIndexes(projectId, 3L, 5, 1);
    assertEquals(5, copy.getIndex());
  }

  @Test
  void duplicateFolder_SkippedCycleChild_LeavesNoIndexGap() {
    // source 8 has children 3 (index 0) and 9 (index 1); 3 is also 8's parent, a corrupt cycle
    var folder3 = new TmsTestFolder();
    folder3.setId(3L);
    folder3.setName("F3");
    folder3.setSubFolders(new ArrayList<>());
    folder3.setIndex(0);
    var folder8 = new TmsTestFolder();
    folder8.setId(8L);
    folder8.setName("F8");
    folder8.setParentTestFolder(folder3);
    folder8.setSubFolders(new ArrayList<>());
    folder8.setIndex(0);
    var folder9 = new TmsTestFolder();
    folder9.setId(9L);
    folder9.setName("F9");
    folder9.setParentTestFolder(folder8);
    folder9.setSubFolders(new ArrayList<>());
    folder9.setIndex(1);
    folder3.setParentTestFolder(folder8);

    when(tmsTestFolderRepository.findAllFolderIdsInHierarchy(projectId, 3L))
        .thenReturn(List.of(3L, 8L, 9L));
    when(tmsTestFolderRepository.findAllById(List.of(3L, 8L, 9L)))
        .thenReturn(List.of(folder3, folder8, folder9));
    var nextId = new AtomicLong(100L);
    var savedIndexes = new HashMap<String, Integer>();
    when(tmsTestFolderMapper.duplicateTestFolder(any(), any())).thenAnswer(invocation -> {
      var copy = new TmsTestFolder();
      copy.setSubFolders(new ArrayList<>());
      return copy;
    });
    when(tmsTestFolderRepository.save(any(TmsTestFolder.class))).thenAnswer(invocation -> {
      TmsTestFolder folder = invocation.getArgument(0);
      folder.setId(nextId.getAndIncrement());
      savedIndexes.put(folder.getName(), folder.getIndex());
      return folder;
    });
    when(tmsTestFolderRepository.findByIdAndProjectId(anyLong(), eq(projectId)))
        .thenReturn(Optional.of(new TmsTestFolder()));
    when(tmsTestFolderRepository.findTestCaseIdsByFolderId(anyLong()))
        .thenReturn(Collections.emptyList());

    sut.duplicateFolder(membershipDetails, user, 3L,
        TmsTestFolderRQ.builder().name("Copy").build());

    assertEquals(0, savedIndexes.get("F8"));
    assertEquals(0, savedIndexes.get("F9"), "skipped child 3 must not leave index 0 empty");
    assertEquals(3, savedIndexes.size());
  }
}
