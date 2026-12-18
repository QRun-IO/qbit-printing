/*
 * Copyright (c) 2021-2025 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2021-2025.  Kingsrook, LLC
 * 651 N Broad St Ste 205 # 6917 | Middletown DE 19709 | United States
 * contact@kingsrook.com
 * https://github.com/Kingsrook/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.printing;


import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.realtime.RealtimeBus;
import com.kingsrook.qqq.backend.core.realtime.RealtimeBusInterface;
import com.kingsrook.qqq.backend.core.realtime.RealtimeMessage;
import com.kingsrook.qqq.backend.core.realtime.RealtimeMetaData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/** The notification bridge joined to an application's QQQ realtime bus: delivery, echo suppression, foreign traffic and a slow transport. */
class PrintingRealtimeBusTest
{
   /** The shared fixture leaves a native context on the thread. */
   @AfterEach
   void clearContext()
   {
      QContext.clear();
   }


   /** Two buses joined to one application each hear a wakeup once, whichever of them published it. */
   @Test
   void wakeupsCrossJoinedBusesExactlyOnce() throws Exception
   {
      QInstance instance = PrintingProcessesTest.fixture().instance();
      PrintingRealtimeBus first = new PrintingRealtimeBus();
      PrintingRealtimeBus second = new PrintingRealtimeBus();
      List<String> firstHeard = new CopyOnWriteArrayList<>();
      List<String> secondHeard = new CopyOnWriteArrayList<>();
      AtomicInteger gaps = new AtomicInteger();
      first.subscribe((tenant, device) -> firstHeard.add(tenant + "/" + device));
      second.subscribe((tenant, device) -> secondHeard.add(tenant + "/" + device));
      second.subscribeGaps(gaps::incrementAndGet);
      first.publish("tenant", "before-join");
      assertEquals(List.of("tenant/before-join"), firstHeard, "An unjoined bus still serves its own JVM");
      AutoCloseable joined = first.join(instance);
      AutoCloseable joinedAgain = first.join(instance);
      AutoCloseable other = second.join(instance);
      try
      {
         first.publish("tenant", "device");
         first.publish("tenant", null);
         await(() -> secondHeard.size() == 2);
         assertEquals(List.of("tenant/device", "tenant/null"), secondHeard);
         second.publish("tenant", "reply");
         await(() -> firstHeard.size() == 4);
         // The transport echoes every message to its publisher; the publisher already delivered it locally and must not hear it twice.
         Thread.sleep(200);
         assertEquals(List.of("tenant/before-join", "tenant/device", "tenant/null", "tenant/reply"), firstHeard);
         assertEquals(List.of("tenant/device", "tenant/null", "tenant/reply"), secondHeard);

         // Other traffic on the application's bus, and malformed printing messages, are not wakeups.
         RealtimeBusInterface transport = RealtimeBus.get(instance);
         transport.publish(new RealtimeMessage().withChannel("table:printing_job").withEvent("record.updated"));
         transport.publish(new RealtimeMessage().withChannel(PrintingRealtimeBus.SHARED_CHANNEL).withEvent("other"));
         transport.publish(message(Map.of("tenant", "tenant")));
         transport.publish(message(Map.of("origin", "elsewhere", "tenant", " ")));
         transport.publish(message(Map.of("origin", "elsewhere")));
         assertEquals(4, firstHeard.size());
         assertEquals(3, secondHeard.size());
         transport.publish(message(Map.of("origin", "elsewhere", "tenant", "tenant", "device", "external")));
         assertEquals("tenant/external", firstHeard.getLast());
         assertEquals("tenant/external", secondHeard.getLast());

         // The transport's own lost-message hint reaches gap listeners, not wakeup listeners.
         transport.publish(new RealtimeMessage().withChannel("instance").withEvent("resync"));
         assertEquals(1, gaps.get());
         assertEquals(5, firstHeard.size());

         // Leaving is counted: the link stays while one user remains, and closing a handle twice counts once.
         joinedAgain.close();
         joinedAgain.close();
         first.publish("tenant", "still-joined");
         await(() -> secondHeard.contains("tenant/still-joined"));
         joined.close();
         first.publish("tenant", "after-leaving");
         transport.publish(message(Map.of("origin", "elsewhere", "tenant", "tenant", "device", "to-the-joined")));
         assertEquals("tenant/after-leaving", firstHeard.getLast(), "A bus that left hears only itself");
         assertEquals("tenant/to-the-joined", secondHeard.getLast());
         assertEquals(0, first.getForwardFailures());
      }
      finally
      {
         other.close();
         RealtimeBus.close(instance);
      }
   }


   /** The committing caller never waits for the transport, and wakeups the transport cannot take are counted, not thrown. */
   @Test
   void aBlockedOrFailingTransportNeverDelaysThePublisher() throws Exception
   {
      QInstance instance = PrintingProcessesTest.fixture().instance();
      instance.withSupplementalMetaData(RealtimeMetaData.of(instance).withBus(new QCodeReference(BlockedBus.class)));
      BlockedBus.release = new CountDownLatch(1);
      PrintingRealtimeBus bus = new PrintingRealtimeBus();
      AtomicInteger heard = new AtomicInteger();
      bus.subscribe((tenant, device) -> heard.incrementAndGet());
      AutoCloseable joined = bus.join(instance);
      try
      {
         long started = System.nanoTime();
         for(int index = 0; index < 1200; index++)
         {
            bus.publish("tenant", "device-" + index);
         }
         assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 5000, "Publishing waited for the transport");
         assertEquals(1200, heard.get(), "Every wakeup reached this JVM's listeners");
         assertTrue(bus.getForwardFailures() >= 1200 - 1024 - 1, "Wakeups beyond the bounded queue are counted as not forwarded");
         BlockedBus.release.countDown();
         long counted = bus.getForwardFailures();
         await(() -> BlockedBus.FAILED.get() > 0);
         await(() -> bus.getForwardFailures() > counted);
      }
      finally
      {
         BlockedBus.release.countDown();
         joined.close();
         RealtimeBus.close(instance);
      }
   }


   /** A transport that blocks until released and then fails every publish. */
   public static final class BlockedBus implements RealtimeBusInterface
   {
      static volatile CountDownLatch release = new CountDownLatch(0);
      static final AtomicInteger FAILED = new AtomicInteger();


      @Override
      public void publish(RealtimeMessage message)
      {
         try
         {
            release.await();
         }
         catch(InterruptedException interrupted)
         {
            Thread.currentThread().interrupt();
         }
         FAILED.incrementAndGet();
         throw new IllegalStateException("The shared bus is unreachable");
      }


      @Override
      public AutoCloseable subscribe(Consumer<RealtimeMessage> listener)
      {
         return () ->
         {
         };
      }
   }


   /** A printing wakeup as another node's bus would publish it. */
   private static RealtimeMessage message(Map<String, String> values)
   {
      Map<String, Serializable> data = new java.util.LinkedHashMap<>(values);
      return new RealtimeMessage().withChannel(PrintingRealtimeBus.SHARED_CHANNEL).withEvent(PrintingRealtimeBus.SHARED_EVENT).withData(data);
   }


   /** A condition the forwarding thread completes shortly. */
   private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException
   {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while(!condition.getAsBoolean())
      {
         assertTrue(System.nanoTime() < end, "Condition was not met in time");
         Thread.sleep(10);
      }
   }
}
