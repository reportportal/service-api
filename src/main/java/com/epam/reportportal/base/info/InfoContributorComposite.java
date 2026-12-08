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

package com.epam.reportportal.base.info;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/**
 * Merges plugin extension info keys into a single info contributor. Contributors may add to the same
 * key when both values are maps (for example several contributors adding entries to
 * {@code extensions.result}); their entries are merged into a new map. Any other duplicate key is
 * a programming error.
 *
 * @author Pavel Bortnik
 */
@Component
@RequiredArgsConstructor
public class InfoContributorComposite implements InfoContributor {

  private static final String EXTENSIONS_KEY = "extensions";

  private final List<ExtensionContributor> infoContributors;

  /**
   * @param excluded type of the extension contributors to leave out
   * @return a composite of the remaining extension contributors
   */
  public InfoContributorComposite without(Class<?> excluded) {
    return new InfoContributorComposite(infoContributors.stream().filter(c -> !excluded.isInstance(c)).toList());
  }

  @Override
  public void contribute(Info.Builder builder) {
    Map<String, Object> extensions = new LinkedHashMap<>();
    infoContributors.stream()
        .map(ExtensionContributor::contribute)
        .flatMap(map -> map.entrySet().stream())
        .forEach(entry -> extensions.merge(entry.getKey(), entry.getValue(),
            (existing, added) -> mergeValues(entry.getKey(), existing, added)));
    builder.withDetail(EXTENSIONS_KEY, extensions);
  }

  private static Object mergeValues(String key, Object existing, Object added) {
    if (existing instanceof Map<?, ?> existingMap && added instanceof Map<?, ?> addedMap) {
      Map<Object, Object> merged = new LinkedHashMap<>(existingMap);
      addedMap.forEach((name, value) -> {
        if (merged.putIfAbsent(name, value) != null) {
          throw new IllegalStateException(
              "Duplicate info key '%s' in extensions.%s".formatted(name, key));
        }
      });
      return merged;
    }
    throw new IllegalStateException("Duplicate info key 'extensions.%s'".formatted(key));
  }
}
