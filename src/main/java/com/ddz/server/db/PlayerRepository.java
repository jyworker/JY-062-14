package com.ddz.server.db;

import org.mindrot.jbcrypt.BCrypt;

import java.sql.*;

public class PlayerRepository {

    private final DatabaseManager dbManager;

    public PlayerRepository() {
        this.dbManager = DatabaseManager.getInstance();
    }

    public long register(String username, String rawPassword, String nickname) {
        if (findByUsername(username) != null) {
            return -1;
        }
        String hashedPassword = BCrypt.hashpw(rawPassword, BCrypt.gensalt(12));
        String sql = "INSERT INTO players (username, password_hash, nickname) VALUES (?, ?, ?)";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, hashedPassword);
            ps.setString(3, nickname);
            int rows = ps.executeUpdate();
            if (rows > 0) {
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        long playerId = rs.getLong(1);
                        initPlayerStats(playerId);
                        return playerId;
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("[PlayerRepository] 注册失败: " + e.getMessage());
        }
        return -1;
    }

    public PlayerInfo login(String username, String rawPassword) {
        String sql = "SELECT id, username, password_hash, nickname FROM players WHERE username = ?";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String storedHash = rs.getString("password_hash");
                    if (BCrypt.checkpw(rawPassword, storedHash)) {
                        return new PlayerInfo(
                                rs.getLong("id"),
                                rs.getString("username"),
                                rs.getString("nickname")
                        );
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("[PlayerRepository] 登录失败: " + e.getMessage());
        }
        return null;
    }

    public PlayerInfo findById(long playerId) {
        String sql = "SELECT id, username, nickname FROM players WHERE id = ?";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new PlayerInfo(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("nickname")
                    );
                }
            }
        } catch (SQLException e) {
            System.err.println("[PlayerRepository] 查询玩家失败: " + e.getMessage());
        }
        return null;
    }

    private Long findByUsername(String username) {
        String sql = "SELECT id FROM players WHERE username = ?";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong("id");
                }
            }
        } catch (SQLException e) {
            System.err.println("[PlayerRepository] 查询用户名失败: " + e.getMessage());
        }
        return null;
    }

    private void initPlayerStats(long playerId) {
        java.time.LocalDate today = java.time.LocalDate.now();
        int week = today.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear());
        String sql = "INSERT INTO player_stats (player_id, stat_date, stat_week) VALUES (?, ?, ?) " +
                "ON DUPLICATE KEY UPDATE player_id = player_id";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, playerId);
            ps.setDate(2, Date.valueOf(today));
            ps.setInt(3, week);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[PlayerRepository] 初始化玩家统计失败: " + e.getMessage());
        }
    }

    public static class PlayerInfo {
        private final long id;
        private final String username;
        private final String nickname;

        public PlayerInfo(long id, String username, String nickname) {
            this.id = id;
            this.username = username;
            this.nickname = nickname;
        }

        public long getId() { return id; }
        public String getUsername() { return username; }
        public String getNickname() { return nickname; }
    }
}
