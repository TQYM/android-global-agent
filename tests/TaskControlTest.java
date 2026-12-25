// SPDX-License-Identifier: Apache-2.0
package com.dsh.agentlite;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class TaskControlTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        TaskControl task = new TaskControl();
        AtomicInteger planner = new AtomicInteger(), main = new AtomicInteger();
        check(task.register(planner::incrementAndGet));
        task.clear();
        check(task.register(main::incrementAndGet));
        task.stop();
        task.stop();
        check(main.get() == 1 && planner.get() == 0);
        check(!task.register(planner::incrementAndGet));
        check(!task.await(new CountDownLatch(0), 1000));
        check(task.stopped());

        TaskControl next = new TaskControl();
        check(next.await(new CountDownLatch(0), 1000));
        check(!next.await(new CountDownLatch(1), 1));
        check(!next.stopped());
        TaskControl.Reply<String> first = new TaskControl.Reply<>();
        first.submit("");
        first.submit("duplicate");
        check("".equals(first.await(next, 1000)));
        TaskControl.Reply<Integer> auth = new TaskControl.Reply<>();
        auth.submit(1);
        check(auth.await(task, 1000) == null);
        check(new TaskControl.Reply<String>().await(next, 1) == null);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch waiting = new CountDownLatch(1) {
                @Override public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
                    entered.countDown();
                    return super.await(timeout, unit);
                }
            };
            Future<Boolean> result = pool.submit(() -> next.await(waiting, 60000));
            check(entered.await(2, TimeUnit.SECONDS));
            next.stop();
            check(!result.get(1, TimeUnit.SECONDS));
            for (int i = 0; i < 1000; i++) {
                TaskControl race = new TaskControl();
                AtomicInteger calls = new AtomicInteger();
                Future<Boolean> registered = pool.submit(() -> race.register(calls::incrementAndGet));
                race.stop();
                check(calls.get() == (registered.get() ? 1 : 0));
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.println("TaskControl OK (1000 cancellation races)");
    }
}
