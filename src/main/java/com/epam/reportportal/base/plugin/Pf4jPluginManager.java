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

package com.epam.reportportal.base.plugin;

import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.PluginTypeEnum.EXTENSION;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.events.domain.PluginDeletedEvent;
import com.epam.reportportal.base.core.events.domain.PluginUploadedEvent;
import com.epam.reportportal.base.core.integration.plugin.PluginLoader;
import com.epam.reportportal.base.core.marketplace.PluginArtifacts;
import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import com.epam.reportportal.base.core.plugin.Plugin;
import com.epam.reportportal.base.core.plugin.PluginInfo;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.IntegrationGroupEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.PluginTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.plugin.PluginFileExtension;
import com.epam.reportportal.base.infrastructure.persistence.filesystem.DataStore;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.activity.PluginActivityResource;
import com.epam.reportportal.base.ws.converter.builders.IntegrationTypeBuilder;
import com.epam.reportportal.extension.ReportPortalExtensionPoint;
import com.epam.reportportal.extension.common.ExtensionPoint;
import com.epam.reportportal.extension.common.IntegrationTypeProperties;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.pf4j.PluginManager;
import org.pf4j.PluginRuntimeException;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;

/**
 * {@link Pf4jPluginManager#uploadingPlugins} Holder for the plugin cleaning job:
 * {@link com.epam.reportportal.base.job.CleanOutdatedPluginsJob} to prevent the removing of the plugins that are still
 * being processed within the database transaction with {@link IntegrationType} in uncommitted state
 */
public class Pf4jPluginManager implements Pf4jPluginBox {

  public static final Logger LOGGER = LoggerFactory.getLogger(Pf4jPluginManager.class);

  private static final long MAXIMUM_UPLOADED_PLUGINS = 50;
  private static final long PLUGIN_LIVE_TIME = 2;

  /**
   * The plugin id and version from an uploaded jar's manifest become part of file system paths and file names, so they
   * must not carry separators or dot segments. The same allow-list as the marketplace install path (PluginArtifacts),
   * including '+' in versions (semver build metadata).
   */

  private final String pluginsDir;
  private final String pluginsTempDir;
  private final String resourcesDir;

  private final Cache<String, Path> uploadingPlugins;

  /**
   * Per-plugin-id locks serializing load/unload so the async startup loader
   * ({@link com.epam.reportportal.base.plugin.PluginStartUpService}) and the scheduled
   * {@link com.epam.reportportal.base.job.LoadPluginsJob} can't race to load/register the same plugin extension bean
   * concurrently.
   */
  private final Map<String, Lock> pluginLocks = new ConcurrentHashMap<>();

  private final PluginLoader pluginLoader;
  private final IntegrationTypeRepository integrationTypeRepository;

  private final PluginManager pluginManager;
  private final AutowireCapableBeanFactory autowireCapableBeanFactory;

  private final ApplicationEventPublisher applicationEventPublisher;

  public Pf4jPluginManager(String pluginsDir, String pluginsTempPath, String resourcesDir,
      PluginLoader pluginLoader,
      IntegrationTypeRepository integrationTypeRepository, PluginManager pluginManager,
      AutowireCapableBeanFactory autowireCapableBeanFactory,
      ApplicationEventPublisher applicationEventPublisher) throws IOException {
    this.pluginsDir = pluginsDir;
    Files.createDirectories(Paths.get(this.pluginsDir));
    this.resourcesDir = resourcesDir;
    Files.createDirectories(Paths.get(this.resourcesDir));
    this.pluginsTempDir = pluginsTempPath;
    Files.createDirectories(Paths.get(this.pluginsTempDir));
    this.autowireCapableBeanFactory = autowireCapableBeanFactory;
    this.applicationEventPublisher = applicationEventPublisher;
    this.pluginLoader = pluginLoader;
    this.integrationTypeRepository = integrationTypeRepository;
    this.uploadingPlugins = CacheBuilder.newBuilder()
        .maximumSize(MAXIMUM_UPLOADED_PLUGINS)
        .expireAfterWrite(Duration.ofMinutes(PLUGIN_LIVE_TIME))
        .build();
    this.pluginManager = pluginManager;
  }

  @Override
  public List<Plugin> getPlugins() {
    return this.pluginManager.getPlugins()
        .stream()
        .flatMap(plugin -> pluginManager.getExtensionClasses(plugin.getPluginId())
            .stream()
            .map(ExtensionPoint::findByExtension)
            .filter(Optional::isPresent)
            .map(it -> new Plugin(plugin.getPluginId(), it.get())))
        .collect(Collectors.toList());
  }

  @Override
  public Optional<Plugin> getPlugin(String type) {
    return getPlugins().stream().filter(p -> p.getType().name().equalsIgnoreCase(type)).findAny();
  }

  @Override
  public <T> Optional<T> getInstance(String name, Class<T> extension) {
    return pluginManager.getExtensions(extension, name).stream().findFirst();
  }

  @Override
  public <T> Optional<T> getInstance(Class<T> extension) {
    return pluginManager.getExtensions(extension).stream().findFirst();
  }

  @Override
  public void startUp() {
    // load and start all enabled plugins of application
    List<IntegrationType> pluginsToLoad = integrationTypeRepository.findAll()
        .stream()
        .filter(IntegrationType::isEnabled)
        .filter(it -> it.getPluginType() == EXTENSION)
        .toList();

    LOGGER.info("Plugin startup: loading {} enabled extension plugin(s)", pluginsToLoad.size());
    long startUpBegin = System.currentTimeMillis();

    pluginsToLoad.forEach(integrationType -> ofNullable(integrationType.getDetails()).ifPresent(
        integrationTypeDetails -> {
          try {
            loadPlugin(integrationType.getName(), integrationTypeDetails);
          } catch (Exception ex) {
            LOGGER.error("Unable to load plugin '{}'", integrationType.getName());
          }
        }));

    LOGGER.info("Plugin startup: finished loading {} plugin(s) in {} ms", pluginsToLoad.size(),
        System.currentTimeMillis() - startUpBegin);
  }

  @Override
  public void shutDown() {
    // stop and unload all plugins
    pluginManager.stopPlugins();
    pluginManager.getPlugins().forEach(p -> pluginManager.unloadPlugin(p.getPluginId()));
  }

  @Override
  public PluginState startUpPlugin(String pluginId) {

    PluginWrapper pluginWrapper = ofNullable(pluginManager.getPlugin(pluginId)).orElseThrow(
        () -> new ReportPortalException(ErrorType.UNABLE_INTERACT_WITH_INTEGRATION,
            "Plugin not found: " + pluginId
        ));

    return pluginManager.startPlugin(pluginWrapper.getPluginId());
  }

  @Override
  public boolean loadPlugin(String pluginId, IntegrationTypeDetails integrationTypeDetails) {
    return withPluginLock(pluginId, () -> doLoadPlugin(pluginId, integrationTypeDetails));
  }

  private boolean doLoadPlugin(String pluginId, IntegrationTypeDetails integrationTypeDetails) {
    long loadBegin = System.currentTimeMillis();
    return ofNullable(integrationTypeDetails.getDetails()).map(details -> {
      String fileName = IntegrationTypeProperties.FILE_NAME.getValue(details)
          .map(String::valueOf)
          .orElseThrow(() -> new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
              Suppliers.formattedSupplier(
                  "'File name' property of the plugin - '{}' is not specified", pluginId).get()
          ));

      Path pluginPath = Paths.get(pluginsDir, fileName);
      boolean cached = Files.exists(pluginPath);
      if (!cached) {
        String fileId = IntegrationTypeProperties.FILE_ID.getValue(details)
            .map(String::valueOf)
            .orElseThrow(() -> new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
                Suppliers.formattedSupplier(
                    "'File id' property of the plugin - '{}' is not specified", pluginId).get()
            ));
        try {
          pluginLoader.copyFromDataStore(fileId, pluginPath, Paths.get(resourcesDir, pluginId));
        } catch (IOException e) {
          throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
              Suppliers.formattedSupplier("Unable to load plugin - '{}' from the data store",
                  pluginId).get()
          );
        }
      } else {
        copyPluginResources(pluginPath, pluginId);
      }

      boolean result = ofNullable(pluginManager.loadPlugin(pluginPath)).map(id -> {
        if (PluginState.STARTED == pluginManager.startPlugin(pluginId)) {
          initPlugin(pluginId);
          applicationEventPublisher.publishEvent(
              new PluginUploadedEvent(createPluginActivityResource(pluginId))
          );
          return true;
        } else {
          return false;
        }
      }).orElse(Boolean.FALSE);

      LOGGER.info(
          "Plugin '{}' load finished: success={} cached={} sizeBytes={} tookMs={}",
          pluginId, result, cached, fileSizeOrUnknown(pluginPath),
          System.currentTimeMillis() - loadBegin
      );
      return result;
    }).orElse(Boolean.FALSE);

  }

  private long fileSizeOrUnknown(Path path) {
    try {
      return Files.size(path);
    } catch (IOException e) {
      return -1;
    }
  }

  private void initPlugin(String pluginId) {
    try {
      Optional<org.pf4j.ExtensionPoint> extensionPoint = this.getInstance(pluginId,
          org.pf4j.ExtensionPoint.class);
      extensionPoint.ifPresent(extension -> LOGGER.info(
          Suppliers.formattedSupplier("Plugin - '{}' initialized.", pluginId)
              .get()));
    } catch (NoClassDefFoundError error) {
      LOGGER.warn("Can't init plugin {}. Error {}. Please, try to load a new version of plugin",
          pluginId, error.getMessage());
    }
  }

  private void copyPluginResources(Path pluginPath, String pluginId) {
    try {
      pluginLoader.copyPluginResource(pluginPath, Paths.get(resourcesDir, pluginId));
    } catch (IOException e) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier("Unable to load resources of the - '{}' plugin", pluginId)
              .get()
      );
    }
  }

  @Override
  public boolean unloadPlugin(IntegrationType integrationType) {
    return withPluginLock(integrationType.getName(), () -> {
      applicationEventPublisher.publishEvent(
          new PluginDeletedEvent(createPluginActivityResource(integrationType))
      );
      boolean unloaded = pluginManager.unloadPlugin(integrationType.getName());
      if (unloaded) {
        destroyDependency(integrationType.getName());
      }
      return unloaded;
    });
  }

  /**
   * Runs {@code action} while holding the lock for {@code pluginId}, serializing it against any other load/unload call
   * for the same plugin id (see {@link #pluginLocks}).
   */
  private <T> T withPluginLock(String pluginId, Supplier<T> action) {
    Lock lock = pluginLocks.computeIfAbsent(pluginId, id -> new ReentrantLock());
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }

  @Override
  public boolean deletePlugin(String pluginId) {
    return integrationTypeRepository.findByName(pluginId).map(this::deletePlugin)
        .orElse(Boolean.TRUE);
  }

  @Override
  public boolean deletePlugin(PluginWrapper pluginWrapper) {
    return integrationTypeRepository.findByName(pluginWrapper.getPluginId()).map(this::deletePlugin)
        .orElseGet(() -> {
          applicationEventPublisher.publishEvent(
              new PluginDeletedEvent(createPluginActivityResource(pluginWrapper.getPluginId()))
          );
          deletePluginResources(Paths.get(resourcesDir, pluginWrapper.getPluginId()).toString());
          destroyDependency(pluginWrapper.getPluginId());
          return pluginManager.deletePlugin(pluginWrapper.getPluginId());
        });
  }

  private boolean deletePlugin(IntegrationType integrationType) {
    Optional<Map<String, Object>> pluginData = ofNullable(integrationType.getDetails()).map(
        IntegrationTypeDetails::getDetails);
    pluginData.ifPresent(this::deletePluginResources);

    boolean pluginRemoved = ofNullable(pluginManager.getPlugin(integrationType.getName())).map(
        pluginWrapper -> {
          destroyDependency(pluginWrapper.getPluginId());
          if (integrationType.isEnabled()) {
            return pluginManager.deletePlugin(integrationType.getName());
          }
          return true;
        }).orElse(Boolean.TRUE);

    boolean pluginFileRemoved = pluginData.map(this::deletePluginFile).orElse(Boolean.TRUE);

    return pluginRemoved && pluginFileRemoved;
  }

  private void deletePluginResources(Map<String, Object> details) {
    IntegrationTypeProperties.RESOURCES_DIRECTORY.getValue(details).map(String::valueOf)
        .ifPresent(this::deletePluginResources);
    IntegrationTypeProperties.FILE_ID.getValue(details).map(String::valueOf)
        .ifPresent(pluginLoader::deleteFromDataStore);
  }

  private void deletePluginResources(String resourcesDir) {
    try {
      FileUtils.deleteDirectory(FileUtils.getFile(resourcesDir));
    } catch (IOException e) {
      throw new ReportPortalException(ErrorType.PLUGIN_REMOVE_ERROR,
          "Unable to delete plugin resources.");
    }
  }

  private boolean deletePluginFile(Map<String, Object> details) {
    return IntegrationTypeProperties.FILE_NAME.getValue(details)
        .map(String::valueOf)
        .map(fileName -> Paths.get(pluginsDir, fileName))
        .map(path -> {
          try {
            if (Files.exists(path)) {
              return Files.deleteIfExists(path);
            } else {
              return true;
            }
          } catch (IOException e) {
            throw new ReportPortalException(ErrorType.PLUGIN_REMOVE_ERROR,
                "Error during plugin file removing from the filesystem: " + e.getMessage()
            );
          }

        })
        .orElse(Boolean.TRUE);
  }

  @Override
  public Optional<PluginWrapper> getPluginById(String id) {
    return ofNullable(pluginManager.getPlugin(id));
  }

  @Override
  public boolean isInUploadingState(String fileName) {
    return uploadingPlugins.asMap().containsKey(fileName);
  }

  @Override
  public IntegrationType uploadPlugin(final String uploadedPluginName,
      final InputStream fileStream) {
    PluginInfo newPluginInfo = resolvePluginInfo(uploadedPluginName, fileStream);
    return withPluginLock(newPluginInfo.getId(),
        () -> doUploadPlugin(newPluginInfo, uploadedPluginName));
  }

  private IntegrationType doUploadPlugin(PluginInfo newPluginInfo,
      final String uploadedPluginName) {
    IntegrationTypeDetails pluginDetails = pluginLoader.resolvePluginDetails(newPluginInfo);

    Optional<PluginWrapper> previousPlugin = getPluginById(newPluginInfo.getId());
    previousPlugin.ifPresent(this::unloadPreviousPlugin);

    return ofNullable(pluginManager.loadPlugin(Paths.get(pluginsTempDir, uploadedPluginName)))
        .map(_ -> {
          IntegrationTypeDetails newPluginDetails = copyPlugin(newPluginInfo, pluginDetails,
              uploadedPluginName);
          try {
            IntegrationType newIntegrationType = startUpPlugin(newPluginDetails);
            previousPlugin.ifPresent(this::deletePreviousPlugin);
            deleteTempPlugin(uploadedPluginName);
            return newIntegrationType;
          } catch (Exception ex) {
            previousPlugin.ifPresent(p -> loadPreviousPlugin(p, newPluginDetails));
            Throwable exception = ex;
            String exMessage = exception.toString();
            while (exception.getCause() != null) {
              exception = exception.getCause();
              exMessage += exception.toString() + "\n";
            }
            throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR, exMessage);
          }
        })
        .orElseThrow(() -> {
          previousPlugin.ifPresent(p -> loadPreviousPlugin(p, pluginDetails));
          deleteTempPlugin(uploadedPluginName);

          return new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
              Suppliers.formattedSupplier("Failed to load new plugin from file = '{}'",
                  uploadedPluginName).get()
          );
        });
  }

  /**
   * Uploads the plugin file to the temp directory and extracts it's info. Presence of the plugin version is mandatory
   *
   * @param fileName   Plugin file name to upload
   * @param fileStream {@link InputStream} of the plugin file
   * @return {@link PluginInfo}
   */
  private PluginInfo resolvePluginInfo(final String fileName, InputStream fileStream) {
    Path tempPluginPath = uploadTempPlugin(fileName, fileStream);

    try {
      PluginInfo newPluginInfo = pluginLoader.extractPluginInfo(tempPluginPath);
      BusinessRule.expect(validatePluginMetaInfo(newPluginInfo), equalTo(Boolean.TRUE))
          .verify(ErrorType.PLUGIN_UPLOAD_ERROR, "Plugin version should be specified.");
      validatePluginIdAndVersion(newPluginInfo);
      return newPluginInfo;
    } catch (PluginRuntimeException e) {
      removeUploadingPlugin(fileName);
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR, e.getMessage());
    } catch (ReportPortalException e) {
      deleteTempPlugin(fileName);
      throw e;
    }
  }

  private void validatePluginIdAndVersion(PluginInfo info) {
    if (!PluginArtifacts.isSafeIdentifier(info.getId())) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          "Plugin id in the manifest is not valid: only letters, digits, '.', '_' and '-' are allowed");
    }
    if (!PluginArtifacts.isSafeVersion(info.getVersion())) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          "Plugin version in the manifest is not valid: only letters, digits, '.', '_', '+' and '-' are allowed");
    }
  }

  /**
   * Upload plugin file to the temporary plugins directory.
   *
   * @param fileName   Plugin file name to upload
   * @param fileStream {@link InputStream} of the plugin file
   * @return {@link Path} to the temporary uploaded  plugin file
   */
  private Path uploadTempPlugin(String fileName, InputStream fileStream) {
    Path pluginsTempDirPath = Paths.get(pluginsTempDir);
    createTempPluginsFolderIfNotExists(pluginsTempDirPath);

    validateFileName(fileName);
    validateFileExtension(fileName);

    try {
      Path pluginPath = Paths.get(pluginsTempDir, fileName);
      addUploadingPlugin(fileName, pluginPath);
      pluginLoader.savePlugin(pluginPath, fileStream);
      return pluginPath;
    } catch (IOException e) {
      removeUploadingPlugin(fileName);
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier(
                  "Unable to copy the new plugin file with name = '{}' to the temp directory", fileName)
              .get()
      );
    }
  }

  /**
   * Create a new temporary directory for plugins if not exists
   *
   * @param path Path of the new directory
   */
  private void createTempPluginsFolderIfNotExists(Path path) {
    if (!Files.isDirectory(path)) {
      try {
        Files.createDirectories(path);
      } catch (IOException e) {

        throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Unable to create directory = '{}'", path).get()
        );
      }
    }
  }

  /**
   * Resolve and validate file type. Allowed values: {@link PluginFileExtension#values()}
   *
   * @param fileName uploaded plugin file name
   */
  private void validateFileExtension(String fileName) {
    String resolvedExtension = FilenameUtils.getExtension(fileName);
    Optional<PluginFileExtension> byExtension = PluginFileExtension.findByExtension(
        "." + resolvedExtension);
    BusinessRule.expect(byExtension, Optional::isPresent)
        .verify(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Unsupported plugin file extension = '{}'",
                resolvedExtension).get()
        );
  }

  /**
   * Rejects file names that could escape the temporary plugins directory.
   *
   * @param fileName uploaded plugin file name
   */
  private void validateFileName(String fileName) {
    BusinessRule.expect(fileName, name -> name != null && !name.isBlank() && !name.contains("..")
            && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf('\0') < 0)
        .verify(ErrorType.PLUGIN_UPLOAD_ERROR, "Plugin file name is not valid");
  }

  /**
   * Add plugin file name to the uploading plugins holder
   *
   * @param fileName Name of the plugin file to put to the
   *                 {@link com.epam.reportportal.base.plugin.Pf4jPluginManager#uploadingPlugins}
   * @param path     Full path to the plugin file
   * @see com.epam.reportportal.base.plugin.Pf4jPluginManager
   */
  private void addUploadingPlugin(String fileName, Path path) {
    uploadingPlugins.put(fileName, path);
  }

  private boolean validatePluginMetaInfo(PluginInfo newPluginInfo) {
    return ofNullable(newPluginInfo.getVersion()).map(StringUtils::isNotBlank)
        .orElse(Boolean.FALSE);
  }

  private void unloadPreviousPlugin(PluginWrapper pluginWrapper) {
    if (!pluginManager.unloadPlugin(pluginWrapper.getPluginId())) {
      throw new ReportPortalException(ErrorType.PLUGIN_REMOVE_ERROR,
          Suppliers.formattedSupplier("Failed to stop old plugin with id = '{}'",
              pluginWrapper.getPluginId()).get()
      );
    }
    destroyDependency(pluginWrapper.getPluginId());
  }

  private void destroyDependency(String name) {
    AbstractAutowireCapableBeanFactory beanFactory = (AbstractAutowireCapableBeanFactory) this.autowireCapableBeanFactory;
    if (beanFactory.containsSingleton(name)) {
      beanFactory.destroySingleton(name);
    }
  }

  /**
   * Validates the new plugin in the temporary plugins' directory, uploads it to the root plugins' directory and to the
   * {@link DataStore}
   *
   * @param newPluginInfo      Resolved {@link PluginInfo} of the new plugin
   * @param uploadedPluginName Original plugin file name
   * @param pluginDetails      {@link IntegrationTypeDetails} with the info about the new plugin
   * @return updated {@link IntegrationTypeDetails}
   */
  private IntegrationTypeDetails copyPlugin(PluginInfo newPluginInfo,
      IntegrationTypeDetails pluginDetails, String uploadedPluginName) {
    String newPluginId = newPluginInfo.getId();
    startUpPlugin(newPluginId);
    validateNewPluginExtensionClasses(newPluginId, uploadedPluginName);
    if (!pluginManager.unloadPlugin(newPluginId)) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier(
              "Failed to unload plugin with id = '{}' before replacing it", newPluginId).get()
      );
    }
    destroyDependency(newPluginId);

    if (newPluginInfo.getDetails() != null) {
      pluginDetails.setDetails(newPluginInfo.getDetails());
    }

    final String newPluginFileName = generatePluginFileName(newPluginInfo, uploadedPluginName);
    IntegrationTypeProperties.FILE_NAME.setValue(pluginDetails, newPluginFileName);

    final String fileId = savePlugin(uploadedPluginName, newPluginFileName);
    IntegrationTypeProperties.FILE_ID.setValue(pluginDetails, fileId);

    copyPluginToRootDirectory(newPluginId, fileId, newPluginFileName);
    removeUploadingPlugin(uploadedPluginName);

    return pluginDetails;
  }

  /**
   * Validates plugin's extension class/classes and reloads the previous plugin if it is present and the validation
   * failed
   *
   * @param newPluginId       Id of the new plugin
   * @param newPluginFileName New plugin file name
   * @see PluginLoader#validatePluginExtensionClasses(PluginWrapper))
   */
  private void validateNewPluginExtensionClasses(String newPluginId, String newPluginFileName) {
    PluginWrapper newPlugin = getPluginById(newPluginId).orElseThrow(
        () -> new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Plugin with id = '{}' has not been found.", newPluginId)
                .get()
        ));
    if (!pluginLoader.validatePluginExtensionClasses(newPlugin)) {
      if (!pluginManager.unloadPlugin(newPluginId)) {
        throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Failed to unload the invalid plugin with id = '{}'",
                newPluginId).get()
        );
      }
      destroyDependency(newPluginId);
      deleteTempPlugin(newPluginFileName);

      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier(
                  "New plugin with id = '{}' doesn't have mandatory extension classes.", newPluginId)
              .get()
      );

    }
  }

  private void deleteTempPlugin(String tempPluginFileName) {
    try {
      pluginLoader.deleteTempPlugin(pluginsTempDir, tempPluginFileName);
    } catch (IOException e) {
      //error during temp plugin is not crucial, temp files cleaning will be delegated to the plugins cleaning job
      LOGGER.error("Error during temp plugin file removing: '{}'", e.getMessage());
    } finally {
      removeUploadingPlugin(tempPluginFileName);
    }
  }

  private String generatePluginFileName(PluginInfo pluginInfo, final String originalFileName) {
    return pluginInfo.getId() + "-" + pluginInfo.getVersion() + "." + FilenameUtils.getExtension(
        originalFileName);
  }

  /**
   * Saves plugin file to the instance of the configured {@link DataStore}
   *
   * @param uploadedPluginName Original plugin file name
   * @param newPluginFileName  New plugin file name
   * @return File id
   */
  private String savePlugin(final String uploadedPluginName, final String newPluginFileName) {
    try (InputStream fileStream = FileUtils.openInputStream(
        FileUtils.getFile(pluginsTempDir, uploadedPluginName))) {
      return pluginLoader.saveToDataStore(newPluginFileName, fileStream);
    } catch (Exception e) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier("Unable to upload new plugin file = '{}' to the data store",
              uploadedPluginName).get()
      );
    }
  }

  private void copyPluginToRootDirectory(final String newPluginId, final String fileId,
      final String newPluginFileName) {
    try {
      pluginLoader.copyFromDataStore(fileId, Paths.get(pluginsDir, newPluginFileName),
          Paths.get(resourcesDir, newPluginId));
    } catch (IOException e) {
      throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
          Suppliers.formattedSupplier(
              "Unable to copy new plugin file = '{}' from the data store to the root directory",
              newPluginFileName
          ).get()
      );
    }
  }

  /**
   * Remove plugin file name from the uploading plugins holder
   *
   * @param fileName Name of the plugin file to remove from the
   *                 {@link com.epam.reportportal.base.plugin.Pf4jPluginManager#uploadingPlugins}
   * @see com.epam.reportportal.base.plugin.Pf4jPluginManager
   */
  private void removeUploadingPlugin(String fileName) {
    uploadingPlugins.invalidate(fileName);
  }

  /**
   * Starts the new plugin and saves it's info as {@link IntegrationType} object in the database
   *
   * @param pluginDetails {@link IntegrationTypeDetails} with the info about the new plugin
   * @return {@link IntegrationType} object with the updated info about the new plugin
   */
  private IntegrationType startUpPlugin(final IntegrationTypeDetails pluginDetails) {

    String newPluginFileName = IntegrationTypeProperties.FILE_NAME.getValue(pluginDetails.getDetails())
        .map(String::valueOf)
        .orElseThrow(
            () -> new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR, "Unable to resolve 'fileName' property"));

    return ofNullable(pluginManager.loadPlugin(Paths.get(pluginsDir, newPluginFileName)))
        .map(newLoadedPluginId -> {
          startUpPlugin(newLoadedPluginId);

          Optional<IntegrationType> oldIntegrationType = integrationTypeRepository.findByName(newLoadedPluginId);
          oldIntegrationType.ifPresent(
              it -> IntegrationTypeProperties.FILE_ID.getValue(pluginDetails.getDetails())
                  .map(String::valueOf)
                  .ifPresent(fileId -> deletePreviousPluginFile(it, fileId)));

          IntegrationTypeBuilder integrationTypeBuilder = oldIntegrationType
              .map(IntegrationTypeBuilder::new)
              .orElseGet(IntegrationTypeBuilder::new);
          integrationTypeBuilder.setName(newLoadedPluginId)
              .setIntegrationGroup(IntegrationGroupEnum.OTHER)
              .setPluginType(PluginTypeEnum.EXTENSION);

          Optional<ReportPortalExtensionPoint> instance =
              getInstance(newLoadedPluginId, ReportPortalExtensionPoint.class);

          instance.ifPresent(extensionPoint -> {
            pluginDetails.getDetails().putAll(extensionPoint.getPluginParams());
            pluginDetails.getDetails()
                .put(IntegrationTypeProperties.RESOURCES_DIRECTORY.getAttribute(),
                    Paths.get(resourcesDir, newLoadedPluginId).toString()
                );
            integrationTypeBuilder.setDetails(pluginDetails);
            integrationTypeBuilder.setIntegrationGroup(
                IntegrationGroupEnum.valueOf(extensionPoint.getIntegrationGroup().name()));
            extensionPoint.getAuthFlow()
                .ifPresent(integrationTypeBuilder::setAuthFlow);
          });

          boolean enabledState = oldIntegrationType.map(IntegrationType::isEnabled).orElse(true);
          integrationTypeBuilder.setEnabled(enabledState);
          IntegrationType saved = integrationTypeRepository.save(integrationTypeBuilder.get());
          if (!enabledState) {
            stopDisabledReplacement(newLoadedPluginId);
          }
          return saved;

        })
        .orElseThrow(() -> new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Error during loading the plugin file = '{}'",
                newPluginFileName).get()
        ));

  }

  /**
   * A new version uploaded over a disabled plugin keeps the disabled flag, and must not keep running
   * either. It is started only so its extension parameters can be read; once the record is saved it
   * is unloaded, as a disabled plugin is at startup. If the unload fails, the plugin cleaning job
   * unloads it on its next pass.
   */
  private void stopDisabledReplacement(String pluginId) {
    if (pluginManager.unloadPlugin(pluginId)) {
      destroyDependency(pluginId);
    } else {
      LOGGER.warn("Plugin '{}' is disabled but could not be unloaded after the upload", pluginId);
    }
  }

  private void deletePreviousPluginFile(IntegrationType oldIntegrationType, String newFileId) {
    try {
      ofNullable(oldIntegrationType.getDetails()).flatMap(
              details -> ofNullable(details.getDetails()))
          .flatMap(IntegrationTypeProperties.FILE_ID::getValue)
          .map(String::valueOf)
          .ifPresent(oldFileId -> {
            if (!oldFileId.equals(newFileId)) {
              pluginLoader.deleteFromDataStore(oldFileId);
            }
          });
    } catch (Exception ex) {
      LOGGER.error("Error during removing old plugin file from the Data store: {}",
          ex.getMessage());
    }
  }

  private void deletePreviousPlugin(PluginWrapper previousPlugin) {
    try {
      Files.deleteIfExists(previousPlugin.getPluginPath());
    } catch (IOException e) {
      LOGGER.error("Unable to delete the old plugin file with id = '{}'",
          previousPlugin.getPluginId());
    }
  }

  /**
   * Load and start up the previous plugin
   *
   * @param previousPlugin   {@link PluginWrapper} with mandatory data for plugin loading:
   *                         {@link PluginWrapper#getPluginPath()}
   * @param newPluginDetails {@link IntegrationTypeDetails} of the plugin which uploading ended up with an error
   * @return {@link PluginState}
   */
  private PluginState loadPreviousPlugin(PluginWrapper previousPlugin,
      IntegrationTypeDetails newPluginDetails) {
    if (previousPlugin.getPluginState() == PluginState.STARTED) {
      return previousPlugin.getPluginState();
    }

    IntegrationTypeProperties.FILE_ID.getValue(newPluginDetails.getDetails()).map(String::valueOf)
        .ifPresent(fileId -> {
          try {
            pluginLoader.deleteFromDataStore(fileId);
          } catch (Exception e) {
            LOGGER.error("Unable to delete new plugin file from the DataStore: '{}'",
                e.getMessage());
          }
        });

    PluginState pluginState = ofNullable(pluginManager.getPlugin(previousPlugin.getPluginId())).map(
        loadedPlugin -> {
          if (previousPlugin.getDescriptor().getVersion()
              .equals(loadedPlugin.getDescriptor().getVersion())) {
            return loadedPlugin.getPluginState();
          } else {
            pluginManager.deletePlugin(loadedPlugin.getPluginId());
            deletePluginResources(
                String.valueOf(Paths.get(resourcesDir, loadedPlugin.getPluginId())));
            return PluginState.DISABLED;
          }
        }).orElse(PluginState.DISABLED);

    if (pluginState != PluginState.STARTED) {
      try {
        Path oldPluginPath = previousPlugin.getPluginPath();
        PluginInfo oldPluginInfo = pluginLoader.extractPluginInfo(oldPluginPath);
        String oldPluginFileName = generatePluginFileName(oldPluginInfo,
            oldPluginPath.toFile().getName());
        try (InputStream fileStream = Files.newInputStream(oldPluginPath)) {
          pluginLoader.saveToDataStore(oldPluginFileName, fileStream);
        } catch (Exception e) {
          throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
              Suppliers.formattedSupplier(
                      "Unable to upload old plugin file = '{}' to the data store", oldPluginFileName)
                  .get()
          );
        }
        copyPluginResources(oldPluginPath, previousPlugin.getPluginId());
        return startUpPlugin(ofNullable(pluginManager.loadPlugin(oldPluginPath)).orElseThrow(
            () -> new ReportPortalException(
                ErrorType.PLUGIN_UPLOAD_ERROR,
                Suppliers.formattedSupplier("Unable to reload previousPlugin with id = '{}': '{}'",
                        previousPlugin.getPluginId())
                    .get()
            )));
      } catch (PluginRuntimeException e) {
        throw new ReportPortalException(ErrorType.PLUGIN_UPLOAD_ERROR,
            Suppliers.formattedSupplier("Unable to reload previousPlugin with id = '{}': '{}'",
                previousPlugin.getPluginId(),
                e.getMessage()
            ).get()
        );
      }
    }

    return PluginState.STARTED;

  }

  private PluginActivityResource createPluginActivityResource(IntegrationType integrationType) {
    PluginActivityResource resource = new PluginActivityResource();
    resource.setId(integrationType.getId());
    resource.setName(integrationType.getName());
    resource.setEnabled(integrationType.isEnabled());
    return resource;
  }

  private PluginActivityResource createPluginActivityResource(String pluginId) {
    PluginActivityResource resource = new PluginActivityResource();
    resource.setName(pluginId);
    return resource;
  }
}
