package us.dateplanner.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.mockito.Mockito;
import us.dateplanner.shared.redis.RedisService;

/** In-memory stand-in for RedisService (TTLs recorded, never expire). */
final class FakeRedis {

    final Map<String, String> data = new HashMap<>();
    final Map<String, Long> ttls = new HashMap<>();
    final RedisService mock = mock(RedisService.class);

    FakeRedis(boolean enabled) {
        when(mock.isEnabled()).thenReturn(enabled);
        when(mock.get(anyString())).thenAnswer(i -> Optional.ofNullable(data.get(i.<String>getArgument(0))));
        Mockito.doAnswer(i -> {
            data.put(i.getArgument(0), i.getArgument(1));
            ttls.put(i.getArgument(0), i.<Duration>getArgument(2).toSeconds());
            return null;
        }).when(mock).set(anyString(), anyString(), any(Duration.class));
        Mockito.doAnswer(i -> {
            data.put(i.getArgument(0), i.getArgument(1));
            return null;
        }).when(mock).set(anyString(), anyString());
        when(mock.delete(anyString())).thenAnswer(i -> {
            ttls.remove(i.<String>getArgument(0));
            return data.remove(i.<String>getArgument(0)) != null;
        });
        when(mock.ttl(anyString())).thenAnswer(i -> ttls.getOrDefault(i.<String>getArgument(0), -2L));
        when(mock.incr(anyString(), anyLong())).thenAnswer(i -> {
            String k = i.getArgument(0);
            long v = Long.parseLong(data.getOrDefault(k, "0")) + 1;
            data.put(k, Long.toString(v));
            if (v == 1) ttls.put(k, i.getArgument(1));
            return v;
        });
        when(mock.incr(anyString(), any(Duration.class))).thenAnswer(i -> {
            String k = i.getArgument(0);
            long v = Long.parseLong(data.getOrDefault(k, "0")) + 1;
            data.put(k, Long.toString(v));
            if (v == 1) ttls.put(k, i.<Duration>getArgument(1).toSeconds());
            return v;
        });
    }
}
