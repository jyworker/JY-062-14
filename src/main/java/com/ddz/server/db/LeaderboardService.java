package com.ddz.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class LeaderboardService {

    public enum LeaderboardType {
        DAILY, WEEKLY, ALL_TIME
    }

    private final DatabaseManager dbManager;

    private final ConcurrentHashMap<LeaderboardType, List<LeaderboardEntry>> cache = new ConcurrentHashMap<>();
    private volatile long lastCacheRefreshTime = 0;
    private static final long CACHE_TTL_MS = 5000;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LeaderboardCacheRefresh");
        t.setDaemon(true);
        return t;
    });

    public LeaderboardService() {
        this.dbManager = DatabaseManager.getInstance();
        refreshAllCaches();
        scheduler.scheduleAtFixedRate(this::refreshAllCaches, CACHE_TTL_MS, CACHE_TTL_MS, TimeUnit.MILLISECONDS);
    }

    public List<LeaderboardEntry> getLeaderboard(LeaderboardType type, int page, int pageSize) {
        List<LeaderboardEntry> cached = cache.get(type);
        if (cached != null) {
            int fromIndex = (page - 1) * pageSize;
            if (fromIndex >= cached.size()) {
                return new ArrayList<>();
            }
            int toIndex = Math.min(fromIndex + pageSize, cached.size());
            return new ArrayList<>(cached.subList(fromIndex, toIndex));
        }

        return queryLeaderboardFromDB(type, page, pageSize);
    }

    private List<LeaderboardEntry> queryLeaderboardFromDB(LeaderboardType type, int page, int pageSize) {
        String scoreColumn;
        String gamesColumn;
        String winsColumn;
        switch (type) {
            case DAILY:
                scoreColumn = "daily_score";
                gamesColumn = "daily_games";
                winsColumn = "daily_wins";
                break;
            case WEEKLY:
                scoreColumn = "weekly_score";
                gamesColumn = "weekly_games";
                winsColumn = "weekly_wins";
                break;
            case ALL_TIME:
            default:
                scoreColumn = "total_score";
                gamesColumn = "total_games";
                winsColumn = "total_wins";
                break;
        }

        String sql = "SELECT ps.player_id, p.nickname, ps." + scoreColumn + " AS score, " +
                "ps." + gamesColumn + " AS games, ps." + winsColumn + " AS wins " +
                "FROM player_stats ps " +
                "INNER JOIN players p ON ps.player_id = p.id " +
                "WHERE ps." + gamesColumn + " > 0 " +
                "ORDER BY ps." + scoreColumn + " DESC, ps." + winsColumn + " DESC " +
                "LIMIT ? OFFSET ?";

        List<LeaderboardEntry> entries = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, pageSize);
            ps.setInt(2, (page - 1) * pageSize);
            try (ResultSet rs = ps.executeQuery()) {
                int rank = (page - 1) * pageSize + 1;
                while (rs.next()) {
                    entries.add(new LeaderboardEntry(
                            rank++,
                            rs.getLong("player_id"),
                            rs.getString("nickname"),
                            rs.getInt("score"),
                            rs.getInt("games"),
                            rs.getInt("wins")
                    ));
                }
            }
        } catch (SQLException e) {
            System.err.println("[LeaderboardService] 查询排行榜失败: " + e.getMessage());
        }
        return entries;
    }

    private void refreshAllCaches() {
        try {
            for (LeaderboardType type : LeaderboardType.values()) {
                List<LeaderboardEntry> topEntries = queryLeaderboardFromDB(type, 1, 1000);
                cache.put(type, topEntries);
            }
            lastCacheRefreshTime = System.currentTimeMillis();
        } catch (Exception e) {
            System.err.println("[LeaderboardService] 刷新排行榜缓存失败: " + e.getMessage());
        }
    }

    public void invalidateCache() {
        refreshAllCaches();
    }

    public int getPlayerRank(LeaderboardType type, long playerId) {
        List<LeaderboardEntry> cached = cache.get(type);
        if (cached != null) {
            for (LeaderboardEntry entry : cached) {
                if (entry.getPlayerId() == playerId) {
                    return entry.getRank();
                }
            }
        }

        String scoreColumn;
        switch (type) {
            case DAILY:
                scoreColumn = "daily_score";
                break;
            case WEEKLY:
                scoreColumn = "weekly_score";
                break;
            case ALL_TIME:
            default:
                scoreColumn = "total_score";
                break;
        }

        String sql = "SELECT COUNT(*) + 1 AS rank FROM player_stats ps " +
                "WHERE ps." + scoreColumn + " > " +
                "(SELECT COALESCE(" + scoreColumn + ", 0) FROM player_stats WHERE player_id = ?) " +
                "AND ps." + scoreColumn + " > 0";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("rank");
                }
            }
        } catch (SQLException e) {
            System.err.println("[LeaderboardService] 查询玩家排名失败: " + e.getMessage());
        }
        return -1;
    }

    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    public static class LeaderboardEntry {
        private final int rank;
        private final long playerId;
        private final String nickname;
        private final int score;
        private final int games;
        private final int wins;

        public LeaderboardEntry(int rank, long playerId, String nickname, int score, int games, int wins) {
            this.rank = rank;
            this.playerId = playerId;
            this.nickname = nickname;
            this.score = score;
            this.games = games;
            this.wins = wins;
        }

        public int getRank() { return rank; }
        public long getPlayerId() { return playerId; }
        public String getNickname() { return nickname; }
        public int getScore() { return score; }
        public int getGames() { return games; }
        public int getWins() { return wins; }
    }
}
