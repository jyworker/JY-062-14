CREATE DATABASE IF NOT EXISTS ddz_game DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE ddz_game;

CREATE TABLE IF NOT EXISTS players (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    nickname VARCHAR(64) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS player_stats (
    player_id BIGINT UNSIGNED NOT NULL,
    total_score INT NOT NULL DEFAULT 0,
    total_games INT NOT NULL DEFAULT 0,
    total_wins INT NOT NULL DEFAULT 0,
    daily_score INT NOT NULL DEFAULT 0,
    daily_games INT NOT NULL DEFAULT 0,
    daily_wins INT NOT NULL DEFAULT 0,
    weekly_score INT NOT NULL DEFAULT 0,
    weekly_games INT NOT NULL DEFAULT 0,
    weekly_wins INT NOT NULL DEFAULT 0,
    stat_date DATE NOT NULL,
    stat_week INT NOT NULL,
    PRIMARY KEY (player_id),
    KEY idx_total_score (total_score DESC),
    KEY idx_daily_score (daily_score DESC),
    KEY idx_weekly_score (weekly_score DESC),
    KEY idx_stat_date (stat_date),
    KEY idx_stat_week (stat_week)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS match_history (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    match_id VARCHAR(32) NOT NULL,
    player_id BIGINT UNSIGNED NOT NULL,
    is_landlord TINYINT(1) NOT NULL DEFAULT 0,
    is_winner TINYINT(1) NOT NULL DEFAULT 0,
    score_change INT NOT NULL DEFAULT 0,
    base_bid INT NOT NULL DEFAULT 0,
    multiplier INT NOT NULL DEFAULT 1,
    is_spring TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_match_id (match_id),
    KEY idx_player_id (player_id),
    KEY idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
