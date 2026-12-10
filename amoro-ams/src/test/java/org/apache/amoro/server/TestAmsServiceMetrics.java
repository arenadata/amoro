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

package org.apache.amoro.server;

import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_CPU_LOAD;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_CPU_TIME;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_GARBAGE_COLLECTOR_COUNT;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_GARBAGE_COLLECTOR_TIME;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_MEMORY_HEAP_COMMITTED;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_MEMORY_HEAP_MAX;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_MEMORY_HEAP_USED;
import static org.apache.amoro.server.AmsServiceMetrics.AMS_JVM_THREADS_COUNT;

import org.apache.amoro.metrics.Gauge;
import org.apache.amoro.metrics.Metric;
import org.apache.amoro.metrics.MetricKey;
import org.apache.amoro.metrics.MetricRegistry;
import org.apache.amoro.server.manager.MetricManager;
import org.junit.Assert;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

public class TestAmsServiceMetrics {
  @TempDir static Path amsHome;
  private static AmoroServiceContainer ams;
  private static String previousHome;
  private static String previousDerbySqlDir;

  @BeforeAll
  public static void before() throws Exception {
    previousHome = System.getProperty(Environments.AMORO_HOME);
    previousDerbySqlDir = System.getProperty("derby.init.sql.dir");
    ams = AmsEnvironment.createServiceContainer(amsHome.toString());
    ams.getServiceConfig().setInteger(AmoroManagementConf.HTTP_SERVER_PORT, 0);
    ams.startRestServices();
  }

  @AfterAll
  public static void after() {
    try {
      if (ams != null) {
        ams.dispose();
      }
    } finally {
      restoreProperty(Environments.AMORO_HOME, previousHome);
      restoreProperty("derby.init.sql.dir", previousDerbySqlDir);
    }
  }

  private static void restoreProperty(String key, String previousValue) {
    if (previousValue == null) {
      System.clearProperty(key);
    } else {
      System.setProperty(key, previousValue);
    }
  }

  @Test
  public void testAmsServiceMetrics() {
    MetricRegistry registry = MetricManager.getInstance().getGlobalRegistry();
    Gauge<Long> heapMx =
        (Gauge<Long>)
            registry
                .getMetrics()
                .get(new MetricKey(AMS_JVM_MEMORY_HEAP_MAX, Collections.emptyMap()));
    Assert.assertTrue(heapMx.getValue().longValue() > 0);

    Gauge<Long> heapUsed =
        (Gauge<Long>)
            registry
                .getMetrics()
                .get(new MetricKey(AMS_JVM_MEMORY_HEAP_USED, Collections.emptyMap()));
    Assert.assertTrue(heapUsed.getValue().longValue() > 0);

    Gauge<Long> heapCommitted =
        (Gauge<Long>)
            registry
                .getMetrics()
                .get(new MetricKey(AMS_JVM_MEMORY_HEAP_COMMITTED, Collections.emptyMap()));
    Assert.assertTrue(heapCommitted.getValue().longValue() > 0);

    Gauge<Integer> threadsCount =
        (Gauge<Integer>)
            registry.getMetrics().get(new MetricKey(AMS_JVM_THREADS_COUNT, Collections.emptyMap()));
    Assert.assertTrue(threadsCount.getValue().intValue() > 0);

    Gauge<Double> cpuLoad =
        (Gauge<Double>)
            registry.getMetrics().get(new MetricKey(AMS_JVM_CPU_LOAD, Collections.emptyMap()));
    Assert.assertNotNull(cpuLoad);

    Gauge<Long> cpuTime =
        (Gauge<Long>)
            registry.getMetrics().get(new MetricKey(AMS_JVM_CPU_TIME, Collections.emptyMap()));
    Assert.assertTrue(cpuTime.getValue().longValue() > 0);

    Map<MetricKey, Metric> metrics = registry.getMetrics();
    Assert.assertTrue(
        metrics.keySet().stream()
            .anyMatch(
                key ->
                    key.getDefine().getName().equals(AMS_JVM_GARBAGE_COLLECTOR_COUNT.getName())));

    Assert.assertTrue(
        metrics.keySet().stream()
            .anyMatch(
                key -> key.getDefine().getName().equals(AMS_JVM_GARBAGE_COLLECTOR_TIME.getName())));
  }
}
