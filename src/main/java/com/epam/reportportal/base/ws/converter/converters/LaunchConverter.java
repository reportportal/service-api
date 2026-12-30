/*
 * Copyright 2025 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.ws.converter.converters;

import static java.util.Optional.ofNullable;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;

import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerStatusCache;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserLoginQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.model.activity.LaunchActivityResource;
import com.epam.reportportal.base.model.launch.LaunchViewModel;
import com.epam.reportportal.base.reporting.LaunchResource;
import com.epam.reportportal.base.reporting.LaunchResourceOld;
import com.epam.reportportal.base.reporting.Mode;
import com.epam.reportportal.base.reporting.RetentionPolicy;
import com.epam.reportportal.base.ws.converter.resource.handler.attribute.ItemAttributeType;
import com.epam.reportportal.base.ws.converter.resource.handler.attribute.ResourceAttributeHandler;
import com.epam.reportportal.base.ws.converter.resource.handler.attribute.resolver.ItemAttributeTypeResolver;
import com.google.common.base.Preconditions;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Maps launch entities to reporting launch resources and related metadata.
 *
 * @author Pavel Bortnik
 */
@Service
public class LaunchConverter {

  public static final String DELETED_USER = "deleted_user";
  public static final Function<Launch, LaunchActivityResource> TO_ACTIVITY_RESOURCE = launch -> {
    LaunchActivityResource resource = new LaunchActivityResource();
    resource.setId(launch.getId());
    resource.setProjectId(launch.getProjectId());
    resource.setName(launch.getName());
    resource.setNumber(launch.getNumber());
    return resource;
  };
  public Function<LaunchResource, LaunchResourceOld> TO_RESOURCE_OLD = resource -> {
    LaunchResourceOld old = new LaunchResourceOld();
    old.setLaunchId(resource.getLaunchId());
    old.setUuid(resource.getUuid());
    old.setName(resource.getName());
    old.setNumber(resource.getNumber());
    old.setDescription(resource.getDescription());
    old.setStatus(resource.getStatus());
    old.setStartTime(resource.getStartTime());
    old.setEndTime(resource.getEndTime());
    old.setLastModified(resource.getLastModified());
    old.setAttributes(resource.getAttributes());
    old.setMode(resource.getMode());
    old.setRetentionPolicy(resource.getRetentionPolicy());
    old.setAnalyzers(resource.getAnalyzers());
    old.setStatisticsResource(resource.getStatisticsResource());
    old.setApproximateDuration(resource.getApproximateDuration());
    old.setHasRetries(resource.isHasRetries());
    old.setOwner(resource.getOwner());
    old.setRerun(resource.isRerun());
    return old;
  };
  @Autowired
  private AnalyzerStatusCache analyzerStatusCache;
  @Autowired
  private UserRepository userRepository;
  @Autowired
  private ItemAttributeTypeResolver itemAttributeTypeResolver;
  @Autowired
  private Map<ItemAttributeType, ResourceAttributeHandler<LaunchResource>>
      resourceAttributeUpdaterMapping;
  @Autowired
  private UserLoginQueries userLoginQueries;
  public Function<Launch, LaunchViewModel> TO_RESOURCE = db -> toResource(db,
      id -> userRepository.findLoginById(id));

  /**
   * Converts the launches of one page, the logins of the owners are read with one query.
   *
   * @param launches launches to convert
   * @return resources in the order of the launches
   */
  public List<LaunchViewModel> toResources(Collection<Launch> launches) {
    Set<Long> ownerIds = launches.stream().map(Launch::getUserId).filter(Objects::nonNull).collect(toSet());
    Map<Long, String> logins = userLoginQueries.findLoginsByIds(ownerIds);
    return launches.stream().map(launch -> toResource(launch, id -> ofNullable(logins.get(id)))).toList();
  }

  private LaunchViewModel toResource(Launch db, Function<Long, Optional<String>> loginResolver) {

    Preconditions.checkNotNull(db);

    LaunchViewModel resource = new LaunchViewModel();
    resource.setLaunchId(db.getId());
    resource.setUuid(db.getUuid());
    resource.setName(db.getName());
    resource.setNumber(db.getNumber());
    resource.setDescription(db.getDescription());
    if (db.getLaunchType() == LaunchTypeEnum.MANUAL || db.getStatus() == null) {
      resource.setStatus(null);
    } else {
      resource.setStatus(db.getStatus().toString());
    }
    resource.setStartTime(db.getStartTime() == null ? null : db.getStartTime());
    resource.setEndTime(db.getEndTime() == null ? null : db.getEndTime());
    ofNullable(db.getLastModified()).ifPresent(resource::setLastModified);
    ofNullable(db.getAttributes()).ifPresent(attributes -> updateAttributes(resource, attributes));
    ofNullable(resource.getAttributes()).ifPresentOrElse(a -> {
    }, () -> resource.setAttributes(Collections.emptySet()));
    resource.setMode(db.getMode() == null ? null : Mode.valueOf(db.getMode().name()));
    resource.setRetentionPolicy(db.getRetentionPolicy() == null ? null :
        RetentionPolicy.valueOf(db.getRetentionPolicy().name()));
    resource.setAnalyzers(analyzerStatusCache.getStartedAnalyzers(db.getId()));
    resource.setStatisticsResource(StatisticsConverter.TO_RESOURCE.apply(db.getStatistics()));
    resource.setApproximateDuration(db.getApproximateDuration());
    resource.setHasRetries(db.isHasRetries());
    ofNullable(db.getUserId()).flatMap(loginResolver)
        .ifPresentOrElse(resource::setOwner, () -> resource.setOwner(DELETED_USER));
    resource.setRerun(db.isRerun());
    resource.setLaunchType(db.getLaunchType());
    return resource;
  }

  private void updateAttributes(LaunchViewModel resource, Set<LaunchAttribute> attributes) {
    final Map<ItemAttributeType, Set<LaunchAttribute>> attributeMapping =
        attributes.stream().collect(groupingBy(
            attr -> itemAttributeTypeResolver.resolve(attr).orElse(ItemAttributeType.UNRESOLVED),
            toSet()
        ));
    attributeMapping.forEach(
        (type, attr) -> resourceAttributeUpdaterMapping.get(type).handle(resource, attr));
  }
}