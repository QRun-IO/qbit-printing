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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.realtime.RealtimeBus;
import com.kingsrook.qqq.backend.core.realtime.RealtimeBusInterface;
import com.kingsrook.qqq.backend.core.realtime.RealtimeMessage;
import org.jspecify.annotations.Nullable;


/***************************************************************************
 ** Host-owned commit notification bridge. Callbacks only schedule bounded work.
 **
 ** A wakeup always reaches the listeners of this JVM directly. Once joined to
 ** the application's QQQ realtime bus (see join), it is also handed to that
 ** bus, so the node holding a device's connection is told whichever node
 ** committed the change. The shared bus is best effort: a wakeup it loses is
 ** recovered by the connection's own reconciliation against the database on
 ** each heartbeat, never by this class. A message carries a tenant and a
 ** device identifier only.
 ***************************************************************************/
public class PrintingRealtimeBus
{
   /** Not a browser channel: QQQ realtime streams accept only instance, user, table and record channels. */
   static final String SHARED_CHANNEL = "qbit-printing";
   static final String SHARED_EVENT = "printing.changed";
   private static final int MAX_QUEUED_FORWARDS = 1024;
   private final CopyOnWriteArrayList<BiConsumer<String, String>> listeners = new CopyOnWriteArrayList<>();
   private final CopyOnWriteArrayList<Runnable> gapListeners = new CopyOnWriteArrayList<>();
   private final ConcurrentHashMap<String, Owner> owners = new ConcurrentHashMap<>();
   private final String origin = UUID.randomUUID().toString();
   private final AtomicLong forwardFailures = new AtomicLong();
   private @Nullable Link link;
   private int joins;


   /** Atomically fence the preceding connection across route providers sharing this host bus. */
   public void acquire(String tenant, String device, String generation, Runnable replaced)
   {
      Owner previous = owners.put(tenant + ":" + device, new Owner(generation, replaced));
      if(previous != null)
      {
         previous.replaced().run();
      }
   }


   /** A replaced connection cannot claim or send even if its local close callback is delayed. */
   public boolean owns(String tenant, String device, String generation)
   {
      Owner current = owners.get(tenant + ":" + device);
      return current != null && current.generation().equals(generation);
   }


   /** Release only the exact generation; old disconnects cannot remove a replacement. */
   public void release(String tenant, String device, String generation)
   {
      owners.computeIfPresent(tenant + ":" + device, (key, owner) -> owner.generation().equals(generation) ? null : owner);
   }


   /** Ownership contains no device token or user credential. */
   private record Owner(String generation, Runnable replaced)
   {
   }


   /** The shared transport, this bus's subscription to it and the bounded worker that hands wakeups to it. */
   private record Link(RealtimeBusInterface transport, AutoCloseable subscription, ExecutorService forwarder)
   {
   }


   /** Register before reading the durable snapshot to avoid a reconnect lost wakeup. */
   public AutoCloseable subscribe(BiConsumer<String, String> listener)
   {
      listeners.add(listener);
      return () -> listeners.remove(listener);
   }


   /***************************************************************************
    ** Be told when the shared bus reports that it may have lost messages (its
    ** resync hint after a reconnect or an overflow), so every local connection
    ** can reconcile against the database at once.
    ***************************************************************************/
   public AutoCloseable subscribeGaps(Runnable listener)
   {
      gapListeners.add(listener);
      return () -> gapListeners.remove(listener);
   }


   /***************************************************************************
    ** Join the application's QQQ realtime bus: in memory on one node, the
    ** configured shared bus (such as Redis) on several. The realtime route
    ** provider does this itself at start; a host calls it only for a service
    ** that publishes without a route provider. Joining again shares the one
    ** link; close every returned handle to leave. One bus joins one application.
    ***************************************************************************/
   public synchronized AutoCloseable join(QInstance instance)
   {
      if(link == null)
      {
         RealtimeBusInterface transport = RealtimeBus.get(Objects.requireNonNull(instance));
         ThreadPoolExecutor forwarder = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(MAX_QUEUED_FORWARDS),
            Thread.ofVirtual().name("printing-realtime-forward").factory(), (task, executor) -> forwardFailures.incrementAndGet());
         link = new Link(transport, transport.subscribe(this::received), forwarder);
      }
      joins++;
      AtomicBoolean left = new AtomicBoolean();
      return () ->
      {
         if(left.compareAndSet(false, true))
         {
            leave();
         }
      };
   }


   /** Drop the link when its last user leaves; queued wakeups are abandoned because the database remains authoritative. */
   private synchronized void leave() throws Exception
   {
      Link current = link;
      if(--joins > 0 || current == null)
      {
         return;
      }
      link = null;
      current.forwarder().shutdownNow();
      current.subscription().close();
   }


   /** Wakeups this bus could not hand to the shared bus (full queue or transport error); connections recover them by reconciliation. */
   public long getForwardFailures()
   {
      return forwardFailures.get();
   }


   /** Publish only after commit. Shared-host implementations must preserve this nonblocking contract. */
   public void publish(String tenant, @Nullable String device)
   {
      deliver(tenant, device);
      Link current;
      synchronized(this)
      {
         current = link;
      }
      if(current != null)
      {
         // The transport may wait on its network; the committing caller never does.
         current.forwarder().execute(() -> forward(current.transport(), tenant, device));
      }
   }


   /** Hand one wakeup to the shared bus, marked with this bus so its own echo is not delivered twice. */
   private void forward(RealtimeBusInterface transport, String tenant, @Nullable String device)
   {
      try
      {
         Map<String, Serializable> data = new LinkedHashMap<>();
         data.put("origin", origin);
         data.put("tenant", tenant);
         if(device != null)
         {
            data.put("device", device);
         }
         transport.publish(new RealtimeMessage().withChannel(SHARED_CHANNEL).withEvent(SHARED_EVENT).withData(data));
      }
      catch(RuntimeException exception)
      {
         forwardFailures.incrementAndGet();
      }
   }


   /** Accept only this QBit's wakeups from other buses, and the transport's own lost-message hint. */
   private void received(RealtimeMessage message)
   {
      if(message.getAudience() == null && "instance".equals(message.getChannel()) && "resync".equals(message.getEvent()))
      {
         for(Runnable listener : gapListeners)
         {
            try
            {
               listener.run();
            }
            catch(RuntimeException ignored)
            {
               // A stopped listener must not stop the others; each connection also reconciles on its own heartbeat.
            }
         }
         return;
      }
      Map<String, Serializable> data = message.getData();
      if(!SHARED_CHANNEL.equals(message.getChannel()) || !SHARED_EVENT.equals(message.getEvent()) || data == null
         || !(data.get("origin") instanceof String sender) || origin.equals(sender) || !(data.get("tenant") instanceof String tenant) || tenant.isBlank())
      {
         return;
      }
      deliver(tenant, data.get("device") instanceof String device && !device.isBlank() ? device : null);
   }


   /** Run this JVM's listeners; none of them performs I/O on the calling thread. */
   private void deliver(String tenant, @Nullable String device)
   {
      for(BiConsumer<String, String> listener : listeners)
      {
         try
         {
            listener.accept(tenant, device);
         }
         catch(RuntimeException ignored)
         {
            // A stopped listener must not turn a successful commit into an apparent failure.
            // Reconnection always reconstructs work from the durable database.
         }
      }
   }
}
