
package ch.bbcag.wrodit.security.ratelimit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import io.github.bucket4j.Bucket;

@Service
public class RateLimitService {

  private final Map<Integer, Bucket> readBuckets = new ConcurrentHashMap<>();
  private final Map<Integer, Bucket> writeBuckets = new ConcurrentHashMap<>();

  private final Map<String, Bucket> readIpBuckets = new ConcurrentHashMap<>();
  private final Map<String, Bucket> writeIpBuckets = new ConcurrentHashMap<>();

  public Bucket getReadBucket(Integer userId) {
    return readBuckets.computeIfAbsent(userId, id -> createReadBucket());
  }

  public Bucket getWriteBucket(Integer userId) {
    return writeBuckets.computeIfAbsent(userId, id -> createWriteBucket());
  }

  public Bucket getReadIpBucket(String ip) {
    return readIpBuckets.computeIfAbsent(ip, id -> createReadBucket());
  }

  public Bucket getWriteIpBucket(String ip) {
    return writeIpBuckets.computeIfAbsent(ip, id -> createWriteBucket());
  }

  private Bucket createReadBucket() {
    return Bucket.builder()
        .addLimit(limit -> limit
            .capacity(100)
            .refillGreedy(100, java.time.Duration.ofMinutes(1)))
        .build();
  }

  private Bucket createWriteBucket() {
    return Bucket.builder()
        .addLimit(limit -> limit
            .capacity(30)
            .refillGreedy(30, java.time.Duration.ofMinutes(1)))
        .build();
  }
}
