package com.epam.reportportal.base.infrastructure.persistence.entity.tms;

import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseOrigin;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsTestCaseStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "tms_test_case", schema = "public")
@EntityListeners(AuditingEntityListener.class)
// Writes only the changed columns: an edit of a test case does not write back a position that a
// concurrent reorder of its folder has changed.
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TmsTestCase implements Serializable {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "name")
  private String name;

  @Column(name = "description", columnDefinition = "TEXT")
  private String description;

  @Column(name = "priority", nullable = false)
  private String priority = "UNSPECIFIED";

  @Column(name = "search_vector", insertable = false, updatable = false)
  private String searchVector; //immutable, because trigger updates this field

  @Column(name = "external_id")
  private String externalId;

  @Column(name = "display_id")
  private String displayId;

  @Enumerated(EnumType.STRING)
  @Column(name = "origin", nullable = false)
  private TmsTestCaseOrigin origin = TmsTestCaseOrigin.MANUAL;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private TmsTestCaseStatus status = TmsTestCaseStatus.READY;

  /**
   * Who made the case Ready (a user or Auto-Ready), set on the Draft to Ready change and cleared when the case goes
   * back to Draft. Null for a case that was created Ready or made Ready before this was recorded.
   */
  @Enumerated(EnumType.STRING)
  @Column(name = "ready_by_type")
  private com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsLifecycleActorType readyByType;

  @Column(name = "ready_by_user_id")
  private Long readyByUserId;

  @Column(name = "ready_at")
  private Instant readyAt;

  /**
   * Set once a fix round of the agent has changed the case ("Modified by agent").
   */
  @Column(name = "modified_by_agent", nullable = false)
  private boolean modifiedByAgent;

  @ManyToOne
  @JoinColumn(name = "project_id", nullable = false)
  private Project project;

  @CreatedDate
  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "source_updated_at")
  private Instant sourceUpdatedAt;

  @OneToMany(mappedBy = "testCase", fetch = FetchType.LAZY)
  @Fetch(FetchMode.SUBSELECT)
  @ToString.Exclude
  private Set<TmsTestCaseAttribute> attributes;

  @OneToMany(mappedBy = "testCase", fetch = FetchType.LAZY)
  @Fetch(FetchMode.SUBSELECT)
  @ToString.Exclude
  private Set<TmsTestCaseVersion> versions;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "test_folder_id", nullable = false)
  private TmsTestFolder testFolder;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "dataset_id")
  private TmsDataset dataset;

  /**
   * Custom order inside the folder. {@code null} means "not ordered yet": such test cases come
   * after the ordered ones, in creation order.
   */
  @Column(name = "position")
  private Long position;

  @ManyToMany(mappedBy = "testCases")
  @Fetch(FetchMode.SUBSELECT)
  @ToString.Exclude
  private Set<TmsTestPlan> testPlans;
}