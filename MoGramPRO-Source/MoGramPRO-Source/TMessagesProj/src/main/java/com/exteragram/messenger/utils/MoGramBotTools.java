package com.exteragram.messenger.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/**
 * MoGram PRO bot tools: special treatment for accounts logged in as bots.
 * Everything here is visible ONLY for bot accounts, never for normal accounts.
 */
public final class MoGramBotTools {

    private static final String PREFS = "mogram_bot_tools_";
    private static final String KEY_FROZEN_NAME = "frozen_original_name";
    private static final String KEY_KILL_BOT = "kill_bot_enabled";
    private static final String KEY_KILL_REPLY = "kill_bot_reply";
    public static final String FREEZE_NAME = "Telegram";
    public static final String FREEZE_ABOUT = "اشعارات الخدمة";
    public static final String DEFAULT_KILL_REPLY = "البوت متوقف مؤقتًا";

    private static final HashSet<Integer> observers = new HashSet<>();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private MoGramBotTools() {}

    private static android.content.SharedPreferences prefs(int account) {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS + account, Context.MODE_PRIVATE);
    }

    public static boolean isBotAccount(int account) {
        try {
            TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
            return user != null && user.bot;
        } catch (Throwable t) {
            return false;
        }
    }

    // --- freeze bot ---

    public static boolean isFrozen(int account) {
        return prefs(account).contains(KEY_FROZEN_NAME);
    }

    /** Name -> "Telegram", about -> "اشعارات الخدمة". Original name is remembered. */
    public static void freezeBot(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) return;
        prefs(account).edit().putString(KEY_FROZEN_NAME, user.first_name == null ? "" : user.first_name).apply();
        setBotInfo(account, FREEZE_NAME, FREEZE_ABOUT, null, null);
    }

    public static void unfreezeBot(int account) {
        String original = prefs(account).getString(KEY_FROZEN_NAME, null);
        prefs(account).edit().remove(KEY_FROZEN_NAME).apply();
        if (original != null) {
            setBotInfo(account, original.isEmpty() ? "Bot" : original, null, null, null);
        }
    }

    /** Edit only the first name of the bot account. */
    public static void editBotName(int account, String firstName) {
        setBotInfo(account, firstName, null, null, null);
    }

    /** Edit only the about/bio of the bot account. */
    public static void editBotAbout(int account, String about) {
        setBotInfo(account, null, about, null, null);
    }

    /** Edit only the chat-start description of the bot account. */
    public static void editBotDescription(int account, String description) {
        setBotInfo(account, null, null, description, null);
    }

    public interface BotInfoCallback {
        void onResult(boolean success, String error);
    }

    /**
     * Bots cannot use account.updateProfile; bots.setBotInfo is the only valid
     * way for a bot session to change its own name, about and chat description.
     */
    public static void setBotInfo(int account, String name, String about, String description, BotInfoCallback callback) {
        org.telegram.tgnet.tl.TL_bots.setBotInfo req = new org.telegram.tgnet.tl.TL_bots.setBotInfo();
        int flags = 0;
        if (name != null) {
            flags |= 8;
            req.name = name;
        }
        if (about != null) {
            flags |= 1;
            req.about = about;
        }
        if (description != null) {
            flags |= 2;
            req.description = description;
        }
        req.flags = flags;
        req.lang_code = "";
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            boolean ok = response instanceof TLRPC.TL_boolTrue;
            String err = error != null && error.text != null ? error.text : (ok ? null : "unknown error");
            mainHandler.post(() -> {
                if (ok && name != null) {
                    TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
                    if (user != null) {
                        user.first_name = name;
                        UserConfig.getInstance(account).saveConfig(true);
                        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.mainUserInfoChanged);
                    }
                }
                if (callback != null) {
                    callback.onResult(ok, err);
                }
            });
        }, ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    public interface BotFullInfoCallback {
        void onResult(String about, String description);
    }

    /** Read the bot's current about (bio) and chat-start description from the server. */
    public static void loadBotInfo(int account, BotFullInfoCallback callback) {
        final String[] out = new String[2];
        final java.util.concurrent.atomic.AtomicInteger pending = new java.util.concurrent.atomic.AtomicInteger(2);
        final Runnable done = () -> {
            if (pending.decrementAndGet() <= 0) {
                mainHandler.post(() -> callback.onResult(out[0], out[1]));
            }
        };
        TLRPC.TL_users_getFullUser req = new TLRPC.TL_users_getFullUser();
        req.id = new TLRPC.TL_inputUserSelf();
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLRPC.TL_users_userFull) {
                TLRPC.UserFull full = ((TLRPC.TL_users_userFull) response).full_user;
                if (full != null) {
                    out[0] = full.about;
                }
            }
            done.run();
        }, ConnectionsManager.RequestFlagFailOnServerErrors);
        org.telegram.tgnet.tl.TL_bots.getBotInfo infoReq = new org.telegram.tgnet.tl.TL_bots.getBotInfo();
        infoReq.flags = 0;
        infoReq.lang_code = "";
        ConnectionsManager.getInstance(account).sendRequest(infoReq, (response, error) -> {
            if (response instanceof org.telegram.tgnet.tl.TL_bots.BotInfo) {
                out[1] = ((org.telegram.tgnet.tl.TL_bots.BotInfo) response).description;
            }
            done.run();
        }, ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    // --- kill bot (auto-reply mode) ---

    public static boolean isKillBotEnabled(int account) {
        return prefs(account).getBoolean(KEY_KILL_BOT, false);
    }

    public static void setKillBot(int account, boolean enabled) {
        prefs(account).edit().putBoolean(KEY_KILL_BOT, enabled).apply();
    }

    public static String getKillBotReply(int account) {
        return prefs(account).getString(KEY_KILL_REPLY, DEFAULT_KILL_REPLY);
    }

    public static void setKillBotReply(int account, String text) {
        prefs(account).edit().putString(KEY_KILL_REPLY, text).apply();
    }

    /** Registers the incoming-message listener used by kill-bot auto reply. */
    public static synchronized void startObservers() {
        if (!observers.isEmpty()) return;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            final int account = a;
            NotificationCenter.getInstance(a).addObserver(new NotificationCenter.NotificationCenterDelegate() {
                @Override
                public void didReceivedNotification(int id, int acc, Object... args) {
                    if (id != NotificationCenter.didReceiveNewMessages) return;
                    try {
                        if (!isBotAccount(account) || !isKillBotEnabled(account)) return;
                        long dialogId = (Long) args[0];
                        @SuppressWarnings("unchecked")
                        ArrayList<MessageObject> messages = (ArrayList<MessageObject>) args[1];
                        if (messages == null || messages.isEmpty()) return;
                        MessageObject last = messages.get(messages.size() - 1);
                        if (last == null || last.isOutOwner() || last.getSenderId() == UserConfig.getInstance(account).clientUserId) return;
                        mainHandler.postDelayed(() -> {
                            try {
                                if (isBotAccount(account) && isKillBotEnabled(account)) {
                                    SendMessagesHelper.getInstance(account).sendMessage(
                                            SendMessagesHelper.SendMessageParams.of(getKillBotReply(account), dialogId));
                                }
                            } catch (Throwable t) {
                                FileLog.e(t);
                            }
                        }, 300);
                    } catch (Throwable t) {
                        FileLog.e(t);
                    }
                }
            }, NotificationCenter.didReceiveNewMessages);
            observers.add(account);
        }
    }

    // --- purge members (excluding admins/owner) ---

    public interface PurgeCallback {
        void onResult(int kicked, int skipped, String error);
    }

    /**
     * Kicks every regular member of a channel/supergroup, skipping the owner and admins.
     */
    public static void purgeMembers(int account, long chatId, PurgeCallback callback) {
        TLRPC.Chat chat = MessagesController.getInstance(account).getChat(chatId);
        if (chat == null || !(chat instanceof TLRPC.TL_channel)) {
            callback.onResult(0, 0, "not a channel/supergroup");
            return;
        }
        purgeStep(account, chat, 0, 0, 0, callback);
    }

    private static void purgeStep(int account, TLRPC.Chat chat, int offset, final int kicked, final int skipped, PurgeCallback callback) {
        TLRPC.TL_channels_getParticipants req = new TLRPC.TL_channels_getParticipants();
        req.channel = MessagesController.getInputChannel(chat);
        req.filter = new TLRPC.TL_channelParticipantsRecent();
        req.offset = offset;
        req.limit = 100;
        req.hash = 0;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.TL_channels_channelParticipants)) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(kicked, skipped, error != null ? error.text : "error"));
                return;
            }
            TLRPC.TL_channels_channelParticipants res = (TLRPC.TL_channels_channelParticipants) response;
            ArrayList<Long> toKick = new ArrayList<>();
            HashSet<Long> adminIds = new HashSet<>();
            for (TLRPC.ChannelParticipant p : res.participants) {
                long pid = p.user_id;
                if (p instanceof TLRPC.TL_channelParticipantCreator || p instanceof TLRPC.TL_channelParticipantAdmin) {
                    adminIds.add(pid);
                }
            }
            for (TLRPC.ChannelParticipant p : res.participants) {
                if (p.user_id == UserConfig.getInstance(account).clientUserId) continue;
                if (adminIds.contains(p.user_id)) continue;
                if (p instanceof TLRPC.TL_channelParticipantCreator || p instanceof TLRPC.TL_channelParticipantAdmin) continue;
                toKick.add(p.user_id);
            }
            if (toKick.isEmpty()) {
                if (offset == 0 || res.count <= offset) {
                    AndroidUtilities.runOnUIThread(() -> callback.onResult(kicked, skipped, null));
                } else {
                    AndroidUtilities.runOnUIThread(() -> callback.onResult(kicked, skipped, null));
                }
                return;
            }
            kickNext(account, chat, new ArrayList<>(toKick), kicked, skipped, callback);
        });
    }

    private static void kickNext(int account, TLRPC.Chat chat, ArrayList<Long> ids, final int kicked, final int skipped, PurgeCallback callback) {
        if (ids.isEmpty()) {
            AndroidUtilities.runOnUIThread(() -> callback.onResult(kicked, skipped, null));
            return;
        }
        long userId = ids.remove(0);
        TLRPC.TL_channels_editBanned req = new TLRPC.TL_channels_editBanned();
        req.channel = MessagesController.getInputChannel(chat);
        TLRPC.TL_inputPeerUser peer = new TLRPC.TL_inputPeerUser();
        peer.user_id = userId;
        peer.access_hash = MessagesController.getInstance(account).getUser(userId) != null
                ? MessagesController.getInstance(account).getUser(userId).access_hash : 0;
        req.participant = peer;
        TLRPC.TL_chatBannedRights rights = new TLRPC.TL_chatBannedRights();
        rights.flags |= 1; // view_messages
        rights.view_messages = true;
        rights.until_date = 0;
        req.banned_rights = rights;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            final int newKicked = error == null ? kicked + 1 : kicked;
            final int newSkipped = error == null ? skipped : skipped + 1;
            mainHandler.postDelayed(() -> kickNext(account, chat, ids, newKicked, newSkipped, callback), 350);
        });
    }

    public static void logCrash(String where, Throwable t) {
        MoGramCrashGuard.log(where, t);
    }
}
