package com.mikle.repository;

import com.mikle.model.Url;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public interface UrlRepository extends JpaRepository<Url, Long> {
    Optional<Url> findByUserIdAndLongUrl(Long userId, String longUrl);

    @Query(value = """
            insert into urls (user_id, long_url, short_url)
            values (:userId, :longUrl, :shortUrl)
            on conflict do nothing
            returning id, user_id, long_url, short_url
            """, nativeQuery = true)
    Optional<Url> insertIfAbsent(
            @Param("userId") Long userId,
            @Param("longUrl") String longUrl,
            @Param("shortUrl") String shortUrl
    );

    Optional<Url> findLongUrlByShortUrl(String shortUrl);

    List<String> findAllShortUrls();

    Optional<Url> findShortUrlByUserIdAndLongUrl(
            Long userId,
            String longUrl
    );

    List<Url> findByUserId(Long userId);

    Optional<Url> findByIdAndUserId(
            Long id,
            Long userId
    );

    @Modifying
    @Transactional
    void deleteByUserId(Long userId);
}
