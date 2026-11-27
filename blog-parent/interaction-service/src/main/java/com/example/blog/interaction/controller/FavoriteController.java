package com.example.blog.interaction.controller;

import com.example.blog.common.Result;
import com.example.blog.common.dto.FavoriteResponseDTO;
import com.example.blog.common.dto.UserArticleDTO;
import com.example.blog.interaction.service.FavoriteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    /** 确保已收藏（幂等：重复调用结果不变，不会翻转） */
    @PostMapping("/api/v1/articles/{id}/favorite")
    public Result<FavoriteResponseDTO> setFavorite(
            @PathVariable String id,
            @RequestHeader("X-User-Id") String userId) {
        return Result.success(favoriteService.setFavorite(id, userId, true));
    }

    /** 确保未收藏（幂等：未收藏时调用也是成功） */
    @DeleteMapping("/api/v1/articles/{id}/favorite")
    public Result<FavoriteResponseDTO> removeFavorite(
            @PathVariable String id,
            @RequestHeader("X-User-Id") String userId) {
        return Result.success(favoriteService.setFavorite(id, userId, false));
    }

    @GetMapping("/api/v1/articles/{id}/favorite")
    public Result<FavoriteResponseDTO> getFavoriteStatus(
            @PathVariable String id,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return Result.success(favoriteService.getFavoriteStatus(id, userId));
    }

    @GetMapping("/api/v1/favorites/user/{userId}")
    public Result<java.util.List<UserArticleDTO>> getUserFavorites(@PathVariable String userId) {
        return Result.success(favoriteService.getUserFavorites(userId));
    }

    @GetMapping("/api/v1/favorites/user/{userId}/count")
    public Result<Long> countUserFavorites(@PathVariable String userId) {
        return Result.success(favoriteService.countUserFavorites(userId));
    }
}
