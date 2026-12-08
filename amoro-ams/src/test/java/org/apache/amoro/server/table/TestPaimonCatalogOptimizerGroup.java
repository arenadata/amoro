/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.amoro.server.table;

import org.apache.amoro.AmoroTable;
import org.apache.amoro.BasicTableTestHelper;
import org.apache.amoro.ServerTableIdentifier;
import org.apache.amoro.TableFormat;
import org.apache.amoro.api.CatalogMeta;
import org.apache.amoro.catalog.BasicCatalogTestHelper;
import org.apache.amoro.config.Configurations;
import org.apache.amoro.formats.paimon.PaimonCatalogFactory;
import org.apache.amoro.formats.paimon.maintenance.PaimonProcessFactory;
import org.apache.amoro.properties.CatalogMetaProperties;
import org.apache.amoro.server.catalog.CatalogManager;
import org.apache.amoro.server.catalog.ExternalCatalog;
import org.apache.amoro.server.scheduler.inline.TableRuntimeRefreshExecutor;
import org.apache.amoro.table.TableIdentifier;
import org.apache.amoro.table.TableProperties;
import org.apache.hadoop.conf.Configuration;
import org.apache.paimon.catalog.Catalog;
import org.apache.paimon.catalog.Identifier;
import org.apache.paimon.schema.Schema;
import org.apache.paimon.schema.SchemaChange;
import org.apache.paimon.types.DataTypes;
import org.junit.Assert;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Catalog {@code table.self-optimizing.group} must reach Paimon tables, and a later refresh must
 * persist a new group. Paimon refresh used to roll back that update.
 */
public class TestPaimonCatalogOptimizerGroup extends AMSTableTestBase {

  private static final String CATALOG_GROUP = "spark4";
  private static final String TABLE_GROUP = "spark-table";
  private static final String UPDATED_CATALOG_GROUP = "spark-catalog";

  public TestPaimonCatalogOptimizerGroup() {
    super(
        new BasicCatalogTestHelper(TableFormat.PAIMON, catalogProperties(CATALOG_GROUP)),
        new BasicTableTestHelper(false, false),
        false);
  }

  @Test
  public void testGroupFromCatalogOnRegisterAndRefresh() throws Exception {
    createDatabase();
    QuietTableService service = newQuietTableService();
    TableRuntimeRefreshExecutor refresher =
        new TableRuntimeRefreshExecutor(service, 1, 60_000L, 100);
    try (Catalog paimon = openPaimonCatalog()) {
      paimon.createTable(paimonIdentifier(), appendOnlySchema(), false);
      service.initialize();
      service.exploreExternalCatalog(externalCatalog());

      ServerTableIdentifier tableId = managedTable();
      DefaultTableRuntime runtime = (DefaultTableRuntime) service.getRuntime(tableId.getId());
      Assert.assertNotNull(runtime);
      Assert.assertEquals(CATALOG_GROUP, runtime.getGroupName());
      Assert.assertEquals(
          CATALOG_GROUP, loadedTable().properties().get(TableProperties.SELF_OPTIMIZING_GROUP));

      paimon.alterTable(
          paimonIdentifier(),
          SchemaChange.setOption(TableProperties.SELF_OPTIMIZING_GROUP, TABLE_GROUP),
          false);
      refresher.execute(runtime);
      Assert.assertEquals(TABLE_GROUP, runtime.getGroupName());
      Assert.assertEquals(
          TABLE_GROUP, runtime.getTableConfiguration().getOptimizingConfig().getOptimizerGroup());

      paimon.alterTable(
          paimonIdentifier(),
          SchemaChange.removeOption(TableProperties.SELF_OPTIMIZING_GROUP),
          false);
      catalogManager().updateCatalog(catalogMetaWithGroup(UPDATED_CATALOG_GROUP));
      refresher.execute(runtime);
      Assert.assertEquals(UPDATED_CATALOG_GROUP, runtime.getGroupName());
      Assert.assertEquals(
          UPDATED_CATALOG_GROUP,
          loadedTable().properties().get(TableProperties.SELF_OPTIMIZING_GROUP));
    } finally {
      refresher.dispose();
      service.dispose();
    }
  }

  private QuietTableService newQuietTableService() {
    PaimonProcessFactory processFactory = new PaimonProcessFactory();
    Map<String, String> pluginProperties = new HashMap<>();
    pluginProperties.put(PaimonProcessFactory.PARTIAL_COMPACT_ENABLED.key(), "true");
    processFactory.open(pluginProperties);
    DefaultTableRuntimeFactory runtimeFactory = new DefaultTableRuntimeFactory();
    runtimeFactory.initialize(List.of(processFactory));
    return new QuietTableService(new Configurations(), catalogManager(), runtimeFactory);
  }

  private ExternalCatalog externalCatalog() {
    return (ExternalCatalog)
        catalogManager().getServerCatalog(BasicTableTestHelper.TEST_CATALOG_NAME);
  }

  private Catalog openPaimonCatalog() {
    PaimonCatalogFactory factory = new PaimonCatalogFactory();
    Map<String, String> properties =
        factory.convertCatalogProperties(
            catalogMeta().getCatalogName(),
            catalogMeta().getCatalogType(),
            catalogMeta().getCatalogProperties());
    return PaimonCatalogFactory.paimonCatalog(properties, new Configuration());
  }

  private AmoroTable<?> loadedTable() {
    return catalogManager()
        .loadTable(
            TableIdentifier.of(
                BasicTableTestHelper.TEST_CATALOG_NAME,
                BasicTableTestHelper.TEST_DB_NAME,
                BasicTableTestHelper.TEST_TABLE_NAME));
  }

  private ServerTableIdentifier managedTable() {
    return tableManager().listManagedTables().stream()
        .filter(table -> BasicTableTestHelper.TEST_TABLE_NAME.equals(table.getTableName()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("Paimon table was not registered"));
  }

  private CatalogMeta catalogMetaWithGroup(String group) {
    CatalogMeta current = catalogMeta();
    Map<String, String> properties = new HashMap<>(current.getCatalogProperties());
    properties.put(groupPropertyKey(), group);
    return new CatalogMeta(
        current.getCatalogName(),
        current.getCatalogType(),
        new HashMap<>(current.getStorageConfigs()),
        new HashMap<>(current.getAuthConfigs()),
        properties);
  }

  private static Map<String, String> catalogProperties(String group) {
    Map<String, String> properties = new HashMap<>();
    properties.put(groupPropertyKey(), group);
    return properties;
  }

  private static String groupPropertyKey() {
    return CatalogMetaProperties.TABLE_PROPERTIES_PREFIX + TableProperties.SELF_OPTIMIZING_GROUP;
  }

  private static Identifier paimonIdentifier() {
    return Identifier.create(
        BasicTableTestHelper.TEST_DB_NAME, BasicTableTestHelper.TEST_TABLE_NAME);
  }

  private static Schema appendOnlySchema() {
    return Schema.newBuilder().column("id", DataTypes.INT()).build();
  }

  /**
   * The production scheduler scans catalogs immediately. This test drives one scan itself, so the
   * scheduled scan must not register the same table concurrently.
   */
  private static final class QuietTableService extends DefaultTableService {

    private QuietTableService(
        Configurations configuration,
        CatalogManager catalogManager,
        DefaultTableRuntimeFactory runtimeFactory) {
      super(configuration, catalogManager, runtimeFactory);
    }

    @Override
    void exploreTableRuntimes() {}
  }
}
