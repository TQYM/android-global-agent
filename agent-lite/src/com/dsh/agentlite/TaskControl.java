// SPDX-License-Identifier: Apache-2.0
package com.dsh.agentlite;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 每轮新建。单一执行线程每次只阻塞于一项工作，UI 线程可以随时停止它。 */
final class TaskControl {
    private volatile boolean stopped;
    private Runnable cancelCurrent;

    boolean stopped() { return stopped; }

    /** 与 stop 互斥。登记失败时调用方不得发起操作。 */
    synchronized boolean register(Runnable cancel) {
        if (stopped) return false;
        if (cancelCurrent != null) throw new IllegalStateException("已有等待中的操作");
        cancelCurrent = cancel;
        return true;
    }

    synchronized void clear() { cancelCurrent = null; }

    void stop() {
        Runnable cancel;
        synchronized (this) {
            if (stopped) return;
            stopped = true;
            cancel = cancelCurrent;
            cancelCurrent = null;
        }
        if (cancel != null) cancel.run();
    }

    /** 仅正常收到信号才返回 true。停止唤醒不能充当用户授权。 */
    boolean await(CountDownLatch signal, long millis) {
        if (!register(signal::countDown)) return false;
        try {
            return signal.await(millis, TimeUnit.MILLISECONDS) && !stopped;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stop();
            return false;
        } finally {
            clear();
        }
    }

    /** 一次交互只接受首个答复。空字符串是明确跳过，null 表示停止或超时。 */
    static final class Reply<T> {
        private final CountDownLatch ready = new CountDownLatch(1);
        private T value;

        synchronized void submit(T answer) {
            if (ready.getCount() != 0) {
                value = answer;
                ready.countDown();
            }
        }

        T await(TaskControl task, long millis) {
            return task.await(ready, millis) ? value : null;
        }
    }
}
