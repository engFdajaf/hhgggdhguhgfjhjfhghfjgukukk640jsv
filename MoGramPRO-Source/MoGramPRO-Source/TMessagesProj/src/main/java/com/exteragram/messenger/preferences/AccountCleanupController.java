package com.exteragram.messenger.preferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.messenger.DialogObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Explicit, account-scoped cleanup. Scan uses server pages from both standard and archive folders. */
public final class AccountCleanupController {
    private AccountCleanupController() {}

    public enum Kind { GROUP_OR_CHANNEL, BOT, PRIVATE_USER }
    public static final class Target {
        public final long dialogId;
        public final Kind kind;
        public final String displayName;
        private final boolean channel;
        private final long chatId;
        private final long accessHash;
        private Target(long id, Kind kind, String name, boolean channel, long chatId, long accessHash) {
            this.dialogId = id; this.kind = kind; this.displayName = name; this.channel = channel;
            this.chatId = chatId; this.accessHash = accessHash;
        }
    }
    public static final class Preview {
        public final int account;
        public final List<Target> groups = new ArrayList<>(), bots = new ArrayList<>(), privateUsers = new ArrayList<>();
        /** True only when both server folders reached a terminal page; never inferred from local cache. */
        public boolean complete;
        private Preview(int account) { this.account = account; }
        public List<Target> all() {
            ArrayList<Target> all = new ArrayList<>(groups); all.addAll(bots); all.addAll(privateUsers); return all;
        }
    }
    public static final class Result {
        public final Target target;
        public final boolean success;
        public final boolean confirmed;
        public final String detail;
        Result(Target t, boolean ok, String detail) { this(t, ok, true, detail); }
        Result(Target t, boolean ok, boolean confirmed, String detail) { target=t; success=ok; this.confirmed=confirmed; this.detail=detail; }
    }
    public static final class Execution {
        public final int account;
        public final List<Result> results = new ArrayList<>();
        private Execution(int a) { account=a; }
    }
    public interface ScanCallback { void onComplete(Preview preview, String error); }
    public interface ExecuteCallback { void onComplete(Execution execution); }

    /** Fetches server pages (100 at a time) from folders 0 and 1; callback is always on UI thread. */
    public static void scan(int account, ScanCallback callback) {
        Preview preview = new Preview(account);
        scanFolder(account, 0, preview, new HashSet<>(), callback);
    }
    private static void scanFolder(int account, int folder, Preview preview, Set<Long> seen, ScanCallback callback) {
        scanPage(account, folder, preview, seen, 0, 0, new TLRPC.TL_inputPeerEmpty(), callback);
    }
    private static void scanPage(int account, int folder, Preview p, Set<Long> seen, int offsetId, int offsetDate, TLRPC.InputPeer offsetPeer, ScanCallback cb) {
        TLRPC.TL_messages_getDialogs req = new TLRPC.TL_messages_getDialogs();
        req.exclude_pinned = true; req.limit = 100; req.offset_id = offsetId; req.offset_date = offsetDate; req.offset_peer = offsetPeer;
        if (folder != 0) { req.flags |= 2; req.folder_id = folder; }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null) { cb.onComplete(p, "Server dialog scan failed: " + error.text); return; }
            if (!(response instanceof TLRPC.messages_Dialogs)) { cb.onComplete(p, "Server returned an unexpected dialog response; preview is incomplete."); return; }
            TLRPC.messages_Dialogs page = (TLRPC.messages_Dialogs) response;
            Map<Long, TLRPC.User> users = new HashMap<>();
            Map<Long, TLRPC.Chat> chats = new HashMap<>();
            for (TLRPC.User u : page.users) users.put(u.id, u);
            for (TLRPC.Chat c : page.chats) chats.put(c.id, c);
            String classificationError = null;
            for (TLRPC.Dialog d : page.dialogs) {
                DialogObject.initDialog(d);
                if (DialogObject.isFolderDialogId(d.id)) continue;
                if (!seen.add(d.id) || DialogObject.isEncryptedDialog(d.id)) continue;
                if (d.id == 0) { classificationError = "A dialog had no resolvable peer; preview is incomplete."; break; }
                if (d.id > 0) {
                    TLRPC.User u = users.get(d.id);
                    if (u == null) u = MessagesController.getInstance(account).getUser(d.id);
                    if (d.id == UserConfig.getInstance(account).getClientUserId()) continue;
                    if (u == null) { classificationError = "A private dialog user could not be resolved; preview is incomplete."; break; }
                    Target target = new Target(d.id, UserObject.isBot(u) ? Kind.BOT : Kind.PRIVATE_USER, UserObject.getUserName(u), false, 0L, u.access_hash);
                    (UserObject.isBot(u) ? p.bots : p.privateUsers).add(target);
                } else {
                    long cid = -d.id;
                    TLRPC.Chat c = chats.get(cid);
                    if (c == null) c = MessagesController.getInstance(account).getChat(cid);
                    if (c == null) { classificationError = "A group or channel could not be resolved; preview is incomplete."; break; }
                    if (c.left || c.kicked) continue;
                    Target t = new Target(d.id, Kind.GROUP_OR_CHANNEL, c.title, ChatObject.isChannel(c), c.id, c.access_hash);
                    p.groups.add(t);
                }
            }
            if (classificationError != null) { cb.onComplete(p, classificationError); return; }
            if (page.dialogs.isEmpty() || !(page instanceof TLRPC.TL_messages_dialogsSlice) || page.dialogs.size() < 100) {
                if (folder == 0) scanFolder(account, 1, p, seen, cb);
                else { p.complete = true; cb.onComplete(p, null); }
                return;
            }
            TLRPC.Dialog last = null;
            for (int i = page.dialogs.size() - 1; i >= 0; i--) {
                TLRPC.Dialog candidate = page.dialogs.get(i);
                DialogObject.initDialog(candidate);
                if (candidate.id != 0 && !DialogObject.isFolderDialogId(candidate.id) && candidate.peer != null && candidate.top_message != 0) {
                    last = candidate;
                    break;
                }
            }
            if (last == null) { cb.onComplete(p, "Pagination stopped because the page has no resolvable conversation peer; preview is incomplete."); return; }
            TLRPC.Message lastMessage = null;
            long lastDialogId = DialogObject.getPeerDialogId(last.peer);
            for (TLRPC.Message m : page.messages) {
                if (m.id == last.top_message && m.peer_id != null && DialogObject.getPeerDialogId(m.peer_id) == lastDialogId) { lastMessage=m; break; }
            }
            if (lastMessage == null || last.top_message == 0) { cb.onComplete(p, "Pagination stopped because the server page lacked its final dialog message; preview is incomplete."); return; }
            TLRPC.InputPeer peer = null;
            if (last.peer instanceof TLRPC.TL_peerUser) {
                TLRPC.User u = users.get(last.peer.user_id);
                if (u != null) { TLRPC.TL_inputPeerUser ip = new TLRPC.TL_inputPeerUser(); ip.user_id = u.id; ip.access_hash = u.access_hash; peer = ip; }
            } else if (last.peer instanceof TLRPC.TL_peerChat) {
                TLRPC.TL_inputPeerChat ip = new TLRPC.TL_inputPeerChat(); ip.chat_id = last.peer.chat_id; peer = ip;
            } else if (last.peer instanceof TLRPC.TL_peerChannel) {
                TLRPC.Chat c = chats.get(last.peer.channel_id);
                if (c != null) { TLRPC.TL_inputPeerChannel ip = new TLRPC.TL_inputPeerChannel(); ip.channel_id = c.id; ip.access_hash = c.access_hash; peer = ip; }
            }
            if (peer == null) { cb.onComplete(p, "Pagination stopped because the final dialog peer could not be resolved; preview is incomplete."); return; }
            scanPage(account, folder, p, seen, last.top_message, lastMessage.date, peer, cb);
        }));
    }

    /** Executes exactly the immutable preview, sequentially; caller must obtain a separate final confirmation. */
    public static void execute(int account, Preview preview, ExecuteCallback callback) {
        if (preview == null || preview.account != account || !preview.complete) {
            Execution e = new Execution(account); callback.onComplete(e); return;
        }
        Execution result = new Execution(account);
        executeAt(account, preview.all(), 0, result, callback);
    }
    private static void executeAt(int account, List<Target> targets, int index, Execution result, ExecuteCallback cb) {
        if (index >= targets.size()) { cb.onComplete(result); return; }
        Target t = targets.get(index);
        MessagesController mc = MessagesController.getInstance(account);
        TLObject req;
        if (t.kind == Kind.GROUP_OR_CHANNEL) {
            TLRPC.Chat chat = mc.getChat(-t.dialogId);
            if (chat != null && (chat.left || chat.kicked)) {
                result.results.add(new Result(t, false, "Skipped: group is no longer available or already left."));
                executeAt(account, targets, index+1, result, cb); return;
            }
            if (t.channel || chat != null && ChatObject.isChannel(chat)) {
                TLRPC.TL_channels_leaveChannel leave = new TLRPC.TL_channels_leaveChannel();
                if (chat != null) leave.channel = MessagesController.getInputChannel(chat);
                else {
                    TLRPC.TL_inputChannel inputChannel = new TLRPC.TL_inputChannel();
                    inputChannel.channel_id = t.chatId; inputChannel.access_hash = t.accessHash;
                    leave.channel = inputChannel;
                }
                req = leave;
            } else {
                TLRPC.TL_messages_deleteChatUser leave = new TLRPC.TL_messages_deleteChatUser();
                leave.chat_id = chat != null ? chat.id : t.chatId; leave.user_id = new TLRPC.TL_inputUserSelf();
                leave.revoke_history = false; req = leave;
            }
        } else if (t.kind == Kind.BOT) {
            TLRPC.InputPeer peer = inputPeer(t);
            if (peer == null) {
                result.results.add(new Result(t, false, "Could not build the bot peer from the scanned server data."));
                executeAt(account, targets, index+1, result, cb); return;
            }
            TLRPC.TL_contacts_block block = new TLRPC.TL_contacts_block(); block.id = peer;
            ConnectionsManager.getInstance(account).sendRequest(block, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                boolean blocked = error == null;
                String blockError = blocked ? null : "Bot block failed: " + error.text;
                deleteOwnHistory(account, t, (removed, removeMessage) -> {
                    boolean ok = blocked && removed;
                    String detail = ok ? "Bot blocked and private dialog removed." :
                            (blockError == null ? "Bot blocked." : blockError) + (removed ? " Private dialog removed." : " " + removeMessage);
                    result.results.add(new Result(t, ok, detail));
                    executeAt(account, targets, index+1, result, cb);
                });
            }));
            return;
        } else {
            deleteOwnHistory(account, t, (removed, detail) -> {
                result.results.add(new Result(t, removed, detail));
                executeAt(account, targets, index+1, result, cb);
            });
            return;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            boolean ok = error == null;
            if (ok && response instanceof TLRPC.Updates) mc.processUpdates((TLRPC.Updates) response, false);
            if (ok) mc.deleteDialog(t.dialogId, 3);
            result.results.add(new Result(t, ok, ok ? "Request succeeded." : "Request failed: " + error.text));
            executeAt(account, targets, index+1, result, cb);
        }));
    }

    private interface HistoryCallback { void onComplete(boolean success, String detail); }

    private static TLRPC.InputPeer inputPeer(Target target) {
        if (target.dialogId > 0) {
            if (target.accessHash == 0) return null;
            TLRPC.TL_inputPeerUser peer = new TLRPC.TL_inputPeerUser();
            peer.user_id = target.dialogId; peer.access_hash = target.accessHash;
            return peer;
        }
        if (target.channel) {
            if (target.accessHash == 0) return null;
            TLRPC.TL_inputPeerChannel peer = new TLRPC.TL_inputPeerChannel();
            peer.channel_id = target.chatId; peer.access_hash = target.accessHash;
            return peer;
        }
        TLRPC.TL_inputPeerChat peer = new TLRPC.TL_inputPeerChat();
        peer.chat_id = target.chatId > 0 ? target.chatId : -target.dialogId;
        return peer;
    }

    /** Clears only this account's private history, then removes its dialog after server confirmation. */
    private static void deleteOwnHistory(int account, Target target, HistoryCallback callback) {
        TLRPC.InputPeer peer = inputPeer(target);
        if (peer == null) { callback.onComplete(false, "The scanned peer has no usable access data."); return; }
        TLRPC.TL_messages_deleteHistory request = new TLRPC.TL_messages_deleteHistory();
        request.peer = peer;
        request.max_id = Integer.MAX_VALUE;
        request.revoke = false;
        request.just_clear = false;
        ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null) { callback.onComplete(false, "Dialog removal failed: " + error.text); return; }
            if (!(response instanceof TLRPC.TL_messages_affectedHistory)) {
                callback.onComplete(false, "Dialog removal returned an unexpected server response."); return;
            }
            TLRPC.TL_messages_affectedHistory affected = (TLRPC.TL_messages_affectedHistory) response;
            MessagesController controller = MessagesController.getInstance(account);
            controller.processNewDifferenceParams(-1, affected.pts, -1, affected.pts_count);
            controller.deleteDialog(target.dialogId, 3);
            callback.onComplete(true, "Private dialog removed from this account.");
        }));
    }
}
