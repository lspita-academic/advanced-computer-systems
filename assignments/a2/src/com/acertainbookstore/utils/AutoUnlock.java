package com.acertainbookstore.utils;

import java.util.concurrent.locks.Lock;

// Source - https://stackoverflow.com/a/26435675
// Posted by Michael Aaron Safyan, modified by community. See post 'Timeline' for change history
// Retrieved 2026-12-08, License - CC BY-SA 3.0

public class AutoUnlock implements AutoCloseable {
  private final Lock lock;

  public static AutoUnlock lock(Lock lock) {
    lock.lock();
    return new AutoUnlock(lock);
  }

  @Override
  public void close() {
    lock.unlock();
  }

  private AutoUnlock(Lock lock) {
    this.lock = lock;
  }
}
