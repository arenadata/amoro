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

import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_COMMITTING_DURATION;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_EXECUTING_DURATION;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IDLE_DURATION;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IN_COMMITTING;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IN_EXECUTING;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IN_IDLE;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IN_PENDING;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_IN_PLANNING;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_PENDING_DURATION;
import static org.apache.amoro.server.table.TableOptimizingMetrics.TABLE_OPTIMIZING_STATUS_PLANNING_DURATION;

import org.apache.amoro.ServerTableIdentifier;
import org.apache.amoro.TableFormat;
import org.apache.amoro.metrics.Gauge;
import org.apache.amoro.metrics.MetricDefine;
import org.apache.amoro.metrics.MetricKey;
import org.apache.amoro.metrics.MetricRegistry;
import org.apache.amoro.server.optimizing.OptimizingStatus;
import org.apache.amoro.shade.guava32.com.google.common.collect.ImmutableMap;
import org.junit.Assert;
import org.junit.Test;

import java.util.Map;

public class TestTableOptimizingMetrics {

  private static final MetricDefine[] IN_STATUS = {
    TABLE_OPTIMIZING_STATUS_IN_IDLE,
    TABLE_OPTIMIZING_STATUS_IN_PENDING,
    TABLE_OPTIMIZING_STATUS_IN_PLANNING,
    TABLE_OPTIMIZING_STATUS_IN_EXECUTING,
    TABLE_OPTIMIZING_STATUS_IN_COMMITTING
  };

  private static final MetricDefine[] DURATIONS = {
    TABLE_OPTIMIZING_STATUS_IDLE_DURATION,
    TABLE_OPTIMIZING_STATUS_PENDING_DURATION,
    TABLE_OPTIMIZING_STATUS_PLANNING_DURATION,
    TABLE_OPTIMIZING_STATUS_EXECUTING_DURATION,
    TABLE_OPTIMIZING_STATUS_COMMITTING_DURATION
  };

  private static final OptimizingStatus[] ACTIVE_FOR_INDEX = {
    OptimizingStatus.IDLE,
    OptimizingStatus.PENDING,
    OptimizingStatus.PLANNING,
    OptimizingStatus.MINOR_OPTIMIZING,
    OptimizingStatus.COMMITTING
  };

  private OptimizingStatus status = OptimizingStatus.IDLE;
  private long statusTime = System.currentTimeMillis();
  private RuntimeException statusFailure;
  private TableOptimizingMetrics metrics;

  @Test
  public void testStatusGaugesFollowRuntimeStatus() {
    MetricRegistry registry = register();
    long before = System.currentTimeMillis();
    statusTime = before - 5_000;

    for (int i = 0; i < ACTIVE_FOR_INDEX.length; i++) {
      status = ACTIVE_FOR_INDEX[i];
      for (int j = 0; j < IN_STATUS.length; j++) {
        long inStatus = gauge(registry, IN_STATUS[j], "default");
        long duration = gauge(registry, DURATIONS[j], "default");
        if (i == j) {
          Assert.assertEquals(1L, inStatus);
          Assert.assertTrue(duration >= before - statusTime);
          Assert.assertTrue(duration <= System.currentTimeMillis() - statusTime);
        } else {
          Assert.assertEquals(0L, inStatus);
          Assert.assertEquals(0L, duration);
        }
      }
    }

    status = OptimizingStatus.MAJOR_OPTIMIZING;
    Assert.assertEquals(1L, gauge(registry, TABLE_OPTIMIZING_STATUS_IN_EXECUTING, "default"));
    status = OptimizingStatus.FULL_OPTIMIZING;
    Assert.assertEquals(1L, gauge(registry, TABLE_OPTIMIZING_STATUS_IN_EXECUTING, "default"));
    Assert.assertEquals(0L, gauge(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "default"));
  }

  @Test
  public void testUnknownStatusDoesNotThrow() {
    MetricRegistry registry = register();
    status = null;
    assertAllZero(registry);

    statusFailure = new IllegalStateException("status unavailable");
    assertAllZero(registry);
  }

  @Test
  public void testOptimizerGroupChangeRetagsRegisteredMetrics() {
    MetricRegistry registry = register();
    Assert.assertNotNull(metric(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "default"));

    metrics.optimizerGroupChanged("default");
    Assert.assertNotNull(metric(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "default"));

    metrics.optimizerGroupChanged("spark");
    Assert.assertNull(metric(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "default"));
    Assert.assertEquals(1L, gauge(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "spark"));
  }

  @Test
  public void testOptimizerGroupChangeBeforeRegister() {
    ServerTableIdentifier identifier =
        ServerTableIdentifier.of("catalog", "database", "table", TableFormat.ICEBERG);
    TableOptimizingMetrics unregistered =
        new TableOptimizingMetrics(identifier, "default", () -> status, () -> statusTime);
    unregistered.optimizerGroupChanged("spark");

    MetricRegistry registry = new MetricRegistry();
    unregistered.register(registry);
    Assert.assertNull(metric(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "default"));
    Assert.assertNotNull(metric(registry, TABLE_OPTIMIZING_STATUS_IN_IDLE, "spark"));
  }

  private MetricRegistry register() {
    ServerTableIdentifier identifier =
        ServerTableIdentifier.of("catalog", "database", "table", TableFormat.ICEBERG);
    metrics =
        new TableOptimizingMetrics(
            identifier,
            "default",
            () -> {
              if (statusFailure != null) {
                throw statusFailure;
              }
              return status;
            },
            () -> statusTime);
    MetricRegistry registry = new MetricRegistry();
    metrics.register(registry);
    return registry;
  }

  private void assertAllZero(MetricRegistry registry) {
    for (MetricDefine define : IN_STATUS) {
      Assert.assertEquals(0L, gauge(registry, define, "default"));
    }
    for (MetricDefine define : DURATIONS) {
      Assert.assertEquals(0L, gauge(registry, define, "default"));
    }
  }

  @SuppressWarnings("unchecked")
  private long gauge(MetricRegistry registry, MetricDefine define, String group) {
    return ((Gauge<Long>) metric(registry, define, group)).getValue();
  }

  private Object metric(MetricRegistry registry, MetricDefine define, String group) {
    Map<String, String> tags =
        ImmutableMap.of(
            "catalog", "catalog", "database", "database", "table", "table", "group", group);
    return registry.getMetrics().get(new MetricKey(define, tags));
  }
}
