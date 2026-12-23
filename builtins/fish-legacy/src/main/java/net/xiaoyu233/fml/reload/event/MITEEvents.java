package net.xiaoyu233.fml.reload.event;

import com.google.common.eventbus.EventBus;
import com.google.common.eventbus.SubscriberExceptionHandler;

public class MITEEvents {
   public static final SubscriberExceptionHandler handler = RegistrationDispatcher::handleException;
   public static final EventBus MITE_EVENT_BUS;

   static {
      MITE_EVENT_BUS = new EventBus(handler);
   }
}
