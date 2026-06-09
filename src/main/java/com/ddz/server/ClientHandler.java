package com.ddz.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.ddz.common.*;
import com.ddz.server.db.LeaderboardService;
import com.ddz.server.db.MatchHistoryRepository;
import com.ddz.server.db.PlayerRepository;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ClientHandler implements Runnable {

    private final Socket socket;
    private final GameRoom gameRoom;
    private PrintWriter out;
    private BufferedReader in;

    private final Player player;
    private long dbPlayerId = -1;

    private static final PlayerRepository playerRepo = new PlayerRepository();
    private static final LeaderboardService leaderboardService = new LeaderboardService();

    public ClientHandler(Socket socket, GameRoom gameRoom) {
        this.socket = socket;
        this.gameRoom = gameRoom;
        this.player = new Player();
    }

    @Override
    public void run() {
        try {
            out = new PrintWriter(socket.getOutputStream(), true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

            String registrationLine = in.readLine();
            if (registrationLine == null) {
                return;
            }

            Message regMsg = Message.fromJson(registrationLine);
            if (regMsg.getType() == MessageType.REGISTER) {
                String playerName = regMsg.a(String.class);
                this.player.setName(playerName);
                gameRoom.addPlayer(this);
            } else if (regMsg.getType() == MessageType.LOGIN) {
                handleLogin(regMsg);
            } else {
                System.out.println("收到非法连接（第一条消息不是REGISTER或LOGIN），已关闭。");
                socket.close();
                return;
            }

            String line;
            while ((line = in.readLine()) != null) {
                Message msg = Message.fromJson(line);
                handleMessage(msg);
            }
        } catch (IOException e) {
            String playerName = (player.getName() != null) ? player.getName() : "[未注册]";
            String playerId = (player.getId() != null) ? player.getId() : "[未知ID]";
            System.out.println("玩家 " + playerName + "(" + playerId + ") 连接异常: " + e.getMessage());
        } finally {
            if (player.getId() != null) {
                gameRoom.removePlayer(player.getId());
            }
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private void handleLogin(Message msg) {
        JSONObject loginData = JSON.parseObject(msg.getContent());
        String username = loginData.getString("username");
        String password = loginData.getString("password");

        PlayerRepository.PlayerInfo playerInfo = playerRepo.login(username, password);
        Map<String, Object> result = new HashMap<>();
        if (playerInfo != null) {
            this.dbPlayerId = playerInfo.getId();
            this.player.setName(playerInfo.getNickname());
            gameRoom.addPlayer(this);
            result.put("success", true);
            result.put("nickname", playerInfo.getNickname());
            result.put("playerId", this.player.getId());
            result.put("dbPlayerId", playerInfo.getId());
        } else {
            result.put("success", false);
            result.put("message", "用户名或密码错误");
        }
        sendMessage(new Message(MessageType.LOGIN_RESULT, result));
    }

    private void handleMessage(Message msg) {
        if (player.getId() == null) {
            if (msg.getType() == MessageType.LOGIN) {
                handleLogin(msg);
            }
            return;
        }

        switch (msg.getType()) {
            case BID:
                int bid = msg.a(Integer.class);
                gameRoom.handleBid(player.getId(), bid);
                break;
            case PLAY:
                List<Card> cardsToPlay = JSON.parseArray(msg.getContent(), Card.class);
                gameRoom.handlePlay(player.getId(), cardsToPlay);
                break;
            case PASS:
                gameRoom.handlePass(player.getId());
                break;
            case CHAT:
                String chatText = msg.a(String.class);
                gameRoom.handleChat(player.getId(), chatText);
                break;
            case READY:
                gameRoom.handleReady(player.getId());
                break;
            case LEADERBOARD:
                handleLeaderboardQuery(msg);
                break;
            default:
                System.out.println("收到来自 " + player.getId() + " 的未知类型消息: " + msg.getType());
                break;
        }
    }

    private void handleLeaderboardQuery(Message msg) {
        JSONObject params = JSON.parseObject(msg.getContent());
        String typeStr = params.getString("type");
        int page = params.getIntValue("page");
        int pageSize = params.getIntValue("pageSize");

        if (page <= 0) page = 1;
        if (pageSize <= 0 || pageSize > 1000) pageSize = 20;

        LeaderboardService.LeaderboardType type;
        switch (typeStr != null ? typeStr.toUpperCase() : "ALL_TIME") {
            case "DAILY":
                type = LeaderboardService.LeaderboardType.DAILY;
                break;
            case "WEEKLY":
                type = LeaderboardService.LeaderboardType.WEEKLY;
                break;
            default:
                type = LeaderboardService.LeaderboardType.ALL_TIME;
                break;
        }

        long start = System.currentTimeMillis();
        List<LeaderboardService.LeaderboardEntry> entries = leaderboardService.getLeaderboard(type, page, pageSize);
        long elapsed = System.currentTimeMillis() - start;

        System.out.println("[LeaderboardService] 排行榜查询耗时: " + elapsed + "ms (type=" + type + ", page=" + page + ", pageSize=" + pageSize + ")");

        List<Map<String, Object>> entryList = new ArrayList<>();
        for (LeaderboardService.LeaderboardEntry entry : entries) {
            Map<String, Object> map = new HashMap<>();
            map.put("rank", entry.getRank());
            map.put("nickname", entry.getNickname());
            map.put("score", entry.getScore());
            map.put("games", entry.getGames());
            map.put("wins", entry.getWins());
            entryList.add(map);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("type", typeStr);
        result.put("page", page);
        result.put("pageSize", pageSize);
        result.put("entries", entryList);
        result.put("queryTimeMs", elapsed);

        if (dbPlayerId > 0) {
            int myRank = leaderboardService.getPlayerRank(type, dbPlayerId);
            result.put("myRank", myRank);
        }

        sendMessage(new Message(MessageType.LEADERBOARD_RESULT, result));
    }

    public void sendMessage(Message message) {
        if (out != null && !socket.isClosed()) {
            out.println(message.toString());
        }
    }

    public Player getPlayer() {
        return player;
    }

    public List<Card> getHand() {
        return player.getHand();
    }

    public void setHand(List<Card> hand) {
        player.setHand(hand);
    }

    public void setLandlord(boolean isLandlord) {
        player.setLandlord(isLandlord);
    }

    public Socket getSocket() {
        return this.socket;
    }

    public long getDbPlayerId() {
        return dbPlayerId;
    }

    public static LeaderboardService getLeaderboardService() {
        return leaderboardService;
    }
}
