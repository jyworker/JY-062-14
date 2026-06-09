package com.ddz.server.db;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class MatchHistoryRepository {

    private final DatabaseManager dbManager;

    public MatchHistoryRepository() {
        this.dbManager = DatabaseManager.getInstance();
    }

    public void saveMatchResult(String matchId, long playerId, boolean isLandlord,
                                boolean isWinner, int scoreChange, int baseBid,
                                int multiplier, boolean isSpring) {
        Connection conn = null;
        try {
            conn = dbManager.getConnection();
            conn.setAutoCommit(false);

            String matchSql = "INSERT INTO match_history (match_id, player_id, is_landlord, is_winner, " +
                    "score_change, base_bid, multiplier, is_spring) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(matchSql)) {
                ps.setString(1, matchId);
                ps.setLong(2, playerId);
                ps.setBoolean(3, isLandlord);
                ps.setBoolean(4, isWinner);
                ps.setInt(5, scoreChange);
                ps.setInt(6, baseBid);
                ps.setInt(7, multiplier);
                ps.setBoolean(8, isSpring);
                ps.executeUpdate();
            }

            updatePlayerStats(conn, playerId, scoreChange, isWinner);

            conn.commit();
        } catch (SQLException e) {
            try {
                if (conn != null) conn.rollback();
            } catch (SQLException ex) {
                System.err.println("[MatchHistoryRepository] 回滚失败: " + ex.getMessage());
            }
            System.err.println("[MatchHistoryRepository] 保存比赛结果失败: " + e.getMessage());
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    System.err.println("[MatchHistoryRepository] 关闭连接失败: " + e.getMessage());
                }
            }
        }
    }

    private void updatePlayerStats(Connection conn, long playerId, int scoreChange, boolean isWinner) throws SQLException {
        java.time.LocalDate today = java.time.LocalDate.now();
        int currentWeek = today.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear());
        java.sql.Date todaySql = java.sql.Date.valueOf(today);

        String checkSql = "SELECT player_id, stat_date, stat_week FROM player_stats WHERE player_id = ?";
        boolean needsReset = false;
        boolean exists = false;
        java.sql.Date storedDate = null;
        int storedWeek = 0;

        try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setLong(1, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    exists = true;
                    storedDate = rs.getDate("stat_date");
                    storedWeek = rs.getInt("stat_week");
                }
            }
        }

        boolean dailyReset = false;
        boolean weeklyReset = false;
        if (exists) {
            java.time.LocalDate storedLocalDate = storedDate.toLocalDate();
            if (!storedLocalDate.equals(today)) {
                dailyReset = true;
            }
            if (storedWeek != currentWeek) {
                weeklyReset = true;
            }
        }

        if (!exists) {
            String insertSql = "INSERT INTO player_stats (player_id, total_score, total_games, total_wins, " +
                    "daily_score, daily_games, daily_wins, weekly_score, weekly_games, weekly_wins, stat_date, stat_week) " +
                    "VALUES (?, ?, 1, ?, ?, 1, ?, ?, 1, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                ps.setLong(1, playerId);
                ps.setInt(2, scoreChange);
                ps.setInt(3, isWinner ? 1 : 0);
                ps.setInt(4, scoreChange);
                ps.setInt(5, isWinner ? 1 : 0);
                ps.setInt(6, scoreChange);
                ps.setInt(7, isWinner ? 1 : 0);
                ps.setDate(8, todaySql);
                ps.setInt(9, currentWeek);
                ps.executeUpdate();
            }
        } else {
            StringBuilder updateSql = new StringBuilder("UPDATE player_stats SET ");
            updateSql.append("total_score = total_score + ?, ");
            updateSql.append("total_games = total_games + 1, ");
            updateSql.append("total_wins = total_wins + ?, ");

            if (dailyReset) {
                updateSql.append("daily_score = ?, ");
                updateSql.append("daily_games = 1, ");
                updateSql.append("daily_wins = ?, ");
            } else {
                updateSql.append("daily_score = daily_score + ?, ");
                updateSql.append("daily_games = daily_games + 1, ");
                updateSql.append("daily_wins = daily_wins + ?, ");
            }

            if (weeklyReset) {
                updateSql.append("weekly_score = ?, ");
                updateSql.append("weekly_games = 1, ");
                updateSql.append("weekly_wins = ?, ");
            } else {
                updateSql.append("weekly_score = weekly_score + ?, ");
                updateSql.append("weekly_games = weekly_games + 1, ");
                updateSql.append("weekly_wins = weekly_wins + ?, ");
            }

            updateSql.append("stat_date = ?, stat_week = ? WHERE player_id = ?");

            try (PreparedStatement ps = conn.prepareStatement(updateSql.toString())) {
                int idx = 1;
                ps.setInt(idx++, scoreChange);
                ps.setInt(idx++, isWinner ? 1 : 0);
                ps.setInt(idx++, dailyReset ? scoreChange : scoreChange);
                ps.setInt(idx++, isWinner ? 1 : 0);
                ps.setInt(idx++, weeklyReset ? scoreChange : scoreChange);
                ps.setInt(idx++, isWinner ? 1 : 0);
                ps.setDate(idx++, todaySql);
                ps.setInt(idx++, currentWeek);
                ps.setLong(idx, playerId);
                ps.executeUpdate();
            }
        }
    }

    public List<MatchRecord> getMatchHistory(long playerId, int page, int pageSize) {
        String sql = "SELECT mh.match_id, mh.is_landlord, mh.is_winner, mh.score_change, " +
                "mh.base_bid, mh.multiplier, mh.is_spring, mh.created_at, p.nickname " +
                "FROM match_history mh " +
                "JOIN players p ON mh.player_id = p.id " +
                "WHERE mh.player_id = ? " +
                "ORDER BY mh.created_at DESC LIMIT ? OFFSET ?";
        List<MatchRecord> records = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, playerId);
            ps.setInt(2, pageSize);
            ps.setInt(3, (page - 1) * pageSize);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    records.add(new MatchRecord(
                            rs.getString("match_id"),
                            rs.getBoolean("is_landlord"),
                            rs.getBoolean("is_winner"),
                            rs.getInt("score_change"),
                            rs.getInt("base_bid"),
                            rs.getInt("multiplier"),
                            rs.getBoolean("is_spring"),
                            rs.getTimestamp("created_at"),
                            rs.getString("nickname")
                    ));
                }
            }
        } catch (SQLException e) {
            System.err.println("[MatchHistoryRepository] 查询历史战绩失败: " + e.getMessage());
        }
        return records;
    }

    public static class MatchRecord {
        private final String matchId;
        private final boolean isLandlord;
        private final boolean isWinner;
        private final int scoreChange;
        private final int baseBid;
        private final int multiplier;
        private final boolean isSpring;
        private final Timestamp createdAt;
        private final String nickname;

        public MatchRecord(String matchId, boolean isLandlord, boolean isWinner,
                           int scoreChange, int baseBid, int multiplier, boolean isSpring,
                           Timestamp createdAt, String nickname) {
            this.matchId = matchId;
            this.isLandlord = isLandlord;
            this.isWinner = isWinner;
            this.scoreChange = scoreChange;
            this.baseBid = baseBid;
            this.multiplier = multiplier;
            this.isSpring = isSpring;
            this.createdAt = createdAt;
            this.nickname = nickname;
        }

        public String getMatchId() { return matchId; }
        public boolean isLandlord() { return isLandlord; }
        public boolean isWinner() { return isWinner; }
        public int getScoreChange() { return scoreChange; }
        public int getBaseBid() { return baseBid; }
        public int getMultiplier() { return multiplier; }
        public boolean isSpring() { return isSpring; }
        public Timestamp getCreatedAt() { return createdAt; }
        public String getNickname() { return nickname; }
    }
}
