package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import com.sunmi.scan.Config;
import kotlin.Metadata;
import kotlin.io.ConstantsKt;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;
import kotlinx.coroutines.scheduling.WorkQueueKt;
import org.apache.http.cookie.ClientCookie;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\bL\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B¹\u0001\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0005\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0006\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0007\u001a\u00020\u0003\u0012\b\b\u0002\u0010\b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\t\u001a\u00020\u0003\u0012\b\b\u0002\u0010\n\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000b\u001a\u00020\u0003\u0012\b\b\u0002\u0010\f\u001a\u00020\u0003\u0012\b\b\u0002\u0010\r\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000e\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u000f\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0010\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0011\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0012\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0013\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0014\u001a\u00020\u0003¢\u0006\u0002\u0010\u0015J\t\u0010<\u001a\u00020\u0003HÆ\u0003J\t\u0010=\u001a\u00020\u0003HÆ\u0003J\t\u0010>\u001a\u00020\u0003HÆ\u0003J\t\u0010?\u001a\u00020\u0003HÆ\u0003J\t\u0010@\u001a\u00020\u0003HÆ\u0003J\t\u0010A\u001a\u00020\u0003HÆ\u0003J\t\u0010B\u001a\u00020\u0003HÆ\u0003J\t\u0010C\u001a\u00020\u0003HÆ\u0003J\t\u0010D\u001a\u00020\u0003HÆ\u0003J\t\u0010E\u001a\u00020\u0003HÆ\u0003J\t\u0010F\u001a\u00020\u0003HÆ\u0003J\t\u0010G\u001a\u00020\u0003HÆ\u0003J\t\u0010H\u001a\u00020\u0003HÆ\u0003J\t\u0010I\u001a\u00020\u0003HÆ\u0003J\t\u0010J\u001a\u00020\u0003HÆ\u0003J\t\u0010K\u001a\u00020\u0003HÆ\u0003J\t\u0010L\u001a\u00020\u0003HÆ\u0003J\t\u0010M\u001a\u00020\u0003HÆ\u0003J½\u0001\u0010N\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u00032\b\b\u0002\u0010\u0005\u001a\u00020\u00032\b\b\u0002\u0010\u0006\u001a\u00020\u00032\b\b\u0002\u0010\u0007\u001a\u00020\u00032\b\b\u0002\u0010\b\u001a\u00020\u00032\b\b\u0002\u0010\t\u001a\u00020\u00032\b\b\u0002\u0010\n\u001a\u00020\u00032\b\b\u0002\u0010\u000b\u001a\u00020\u00032\b\b\u0002\u0010\f\u001a\u00020\u00032\b\b\u0002\u0010\r\u001a\u00020\u00032\b\b\u0002\u0010\u000e\u001a\u00020\u00032\b\b\u0002\u0010\u000f\u001a\u00020\u00032\b\b\u0002\u0010\u0010\u001a\u00020\u00032\b\b\u0002\u0010\u0011\u001a\u00020\u00032\b\b\u0002\u0010\u0012\u001a\u00020\u00032\b\b\u0002\u0010\u0013\u001a\u00020\u00032\b\b\u0002\u0010\u0014\u001a\u00020\u0003HÆ\u0001J\u0013\u0010O\u001a\u00020P2\b\u0010Q\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010R\u001a\u00020SHÖ\u0001J\t\u0010T\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\r\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0016\u0010\u0017\"\u0004\b\u0018\u0010\u0019R\u001e\u0010\u000e\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001a\u0010\u0017\"\u0004\b\u001b\u0010\u0019R\u001e\u0010\u000b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001c\u0010\u0017\"\u0004\b\u001d\u0010\u0019R\u001e\u0010\u0005\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001e\u0010\u0017\"\u0004\b\u001f\u0010\u0019R\u001e\u0010\b\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b \u0010\u0017\"\u0004\b!\u0010\u0019R\u001e\u0010\n\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\"\u0010\u0017\"\u0004\b#\u0010\u0019R\u001e\u0010\t\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b$\u0010\u0017\"\u0004\b%\u0010\u0019R\u001e\u0010\u0007\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b&\u0010\u0017\"\u0004\b'\u0010\u0019R\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b(\u0010\u0017\"\u0004\b)\u0010\u0019R\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b*\u0010\u0017\"\u0004\b+\u0010\u0019R\u001e\u0010\u0006\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b,\u0010\u0017\"\u0004\b-\u0010\u0019R\u001e\u0010\u0014\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b.\u0010\u0017\"\u0004\b/\u0010\u0019R\u001e\u0010\u0013\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b0\u0010\u0017\"\u0004\b1\u0010\u0019R\u001e\u0010\u0012\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b2\u0010\u0017\"\u0004\b3\u0010\u0019R\u001e\u0010\u0010\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b4\u0010\u0017\"\u0004\b5\u0010\u0019R\u001e\u0010\u0011\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b6\u0010\u0017\"\u0004\b7\u0010\u0019R\u001e\u0010\u000f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b8\u0010\u0017\"\u0004\b9\u0010\u0019R\u001e\u0010\f\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b:\u0010\u0017\"\u0004\b;\u0010\u0019¨\u0006U"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/DiagnosticModel;", "", "tid", "", "sn", "brand", "type", "mid", "cpu", "memory", "disk", "battery", ClientCookie.VERSION_ATTR, "activeSession", "activeUser", "userRole", "unsyncedSale", "unsyncedTopup", "unsyncedRefund", "unsyncedCloseCashier", "unreleasedKit", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getActiveSession", "()Ljava/lang/String;", "setActiveSession", "(Ljava/lang/String;)V", "getActiveUser", "setActiveUser", "getBattery", "setBattery", "getBrand", "setBrand", "getCpu", "setCpu", "getDisk", "setDisk", "getMemory", "setMemory", "getMid", "setMid", "getSn", "setSn", "getTid", "setTid", "getType", "setType", "getUnreleasedKit", "setUnreleasedKit", "getUnsyncedCloseCashier", "setUnsyncedCloseCashier", "getUnsyncedRefund", "setUnsyncedRefund", "getUnsyncedSale", "setUnsyncedSale", "getUnsyncedTopup", "setUnsyncedTopup", "getUserRole", "setUserRole", "getVersion", "setVersion", "component1", "component10", "component11", "component12", "component13", "component14", "component15", "component16", "component17", "component18", "component2", "component3", "component4", "component5", "component6", "component7", "component8", "component9", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class DiagnosticModel {

    @SerializedName("active_session")
    private String activeSession;

    @SerializedName("active_user")
    private String activeUser;

    @SerializedName("battery")
    private String battery;

    @SerializedName("brand")
    private String brand;

    @SerializedName("cpu")
    private String cpu;

    @SerializedName("disk")
    private String disk;

    @SerializedName("memory")
    private String memory;

    @SerializedName("mid")
    private String mid;

    @SerializedName("sn")
    private String sn;

    @SerializedName("tid")
    private String tid;

    @SerializedName("type")
    private String type;

    @SerializedName("unreleased_kit")
    private String unreleasedKit;

    @SerializedName("unsynced_close_cashier")
    private String unsyncedCloseCashier;

    @SerializedName("unsynced_refund")
    private String unsyncedRefund;

    @SerializedName("unsynced_sale")
    private String unsyncedSale;

    @SerializedName("unsynced_topup")
    private String unsyncedTopup;

    @SerializedName("user_role")
    private String userRole;

    @SerializedName(ClientCookie.VERSION_ATTR)
    private String version;

    public DiagnosticModel() {
        this(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, 262143, null);
    }

    public final String getTid() {
        return this.tid;
    }

    public final String getVersion() {
        return this.version;
    }

    public final String getActiveSession() {
        return this.activeSession;
    }

    public final String getActiveUser() {
        return this.activeUser;
    }

    public final String getUserRole() {
        return this.userRole;
    }

    public final String getUnsyncedSale() {
        return this.unsyncedSale;
    }

    public final String getUnsyncedTopup() {
        return this.unsyncedTopup;
    }

    public final String getUnsyncedRefund() {
        return this.unsyncedRefund;
    }

    public final String getUnsyncedCloseCashier() {
        return this.unsyncedCloseCashier;
    }

    public final String getUnreleasedKit() {
        return this.unreleasedKit;
    }

    public final String getSn() {
        return this.sn;
    }

    public final String getBrand() {
        return this.brand;
    }

    public final String getType() {
        return this.type;
    }

    public final String getMid() {
        return this.mid;
    }

    public final String getCpu() {
        return this.cpu;
    }

    public final String getMemory() {
        return this.memory;
    }

    public final String getDisk() {
        return this.disk;
    }

    public final String getBattery() {
        return this.battery;
    }

    public final DiagnosticModel copy(String tid, String sn, String brand, String type, String mid, String cpu, String memory, String disk, String battery, String version, String activeSession, String activeUser, String userRole, String unsyncedSale, String unsyncedTopup, String unsyncedRefund, String unsyncedCloseCashier, String unreleasedKit) {
        Intrinsics.checkNotNullParameter(tid, "tid");
        Intrinsics.checkNotNullParameter(sn, "sn");
        Intrinsics.checkNotNullParameter(brand, "brand");
        Intrinsics.checkNotNullParameter(type, "type");
        Intrinsics.checkNotNullParameter(mid, "mid");
        Intrinsics.checkNotNullParameter(cpu, "cpu");
        Intrinsics.checkNotNullParameter(memory, "memory");
        Intrinsics.checkNotNullParameter(disk, "disk");
        Intrinsics.checkNotNullParameter(battery, "battery");
        Intrinsics.checkNotNullParameter(version, ClientCookie.VERSION_ATTR);
        Intrinsics.checkNotNullParameter(activeSession, "activeSession");
        Intrinsics.checkNotNullParameter(activeUser, "activeUser");
        Intrinsics.checkNotNullParameter(userRole, "userRole");
        Intrinsics.checkNotNullParameter(unsyncedSale, "unsyncedSale");
        Intrinsics.checkNotNullParameter(unsyncedTopup, "unsyncedTopup");
        Intrinsics.checkNotNullParameter(unsyncedRefund, "unsyncedRefund");
        Intrinsics.checkNotNullParameter(unsyncedCloseCashier, "unsyncedCloseCashier");
        Intrinsics.checkNotNullParameter(unreleasedKit, "unreleasedKit");
        return new DiagnosticModel(tid, sn, brand, type, mid, cpu, memory, disk, battery, version, activeSession, activeUser, userRole, unsyncedSale, unsyncedTopup, unsyncedRefund, unsyncedCloseCashier, unreleasedKit);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DiagnosticModel)) {
            return false;
        }
        DiagnosticModel diagnosticModel = (DiagnosticModel) other;
        return Intrinsics.areEqual(this.tid, diagnosticModel.tid) && Intrinsics.areEqual(this.sn, diagnosticModel.sn) && Intrinsics.areEqual(this.brand, diagnosticModel.brand) && Intrinsics.areEqual(this.type, diagnosticModel.type) && Intrinsics.areEqual(this.mid, diagnosticModel.mid) && Intrinsics.areEqual(this.cpu, diagnosticModel.cpu) && Intrinsics.areEqual(this.memory, diagnosticModel.memory) && Intrinsics.areEqual(this.disk, diagnosticModel.disk) && Intrinsics.areEqual(this.battery, diagnosticModel.battery) && Intrinsics.areEqual(this.version, diagnosticModel.version) && Intrinsics.areEqual(this.activeSession, diagnosticModel.activeSession) && Intrinsics.areEqual(this.activeUser, diagnosticModel.activeUser) && Intrinsics.areEqual(this.userRole, diagnosticModel.userRole) && Intrinsics.areEqual(this.unsyncedSale, diagnosticModel.unsyncedSale) && Intrinsics.areEqual(this.unsyncedTopup, diagnosticModel.unsyncedTopup) && Intrinsics.areEqual(this.unsyncedRefund, diagnosticModel.unsyncedRefund) && Intrinsics.areEqual(this.unsyncedCloseCashier, diagnosticModel.unsyncedCloseCashier) && Intrinsics.areEqual(this.unreleasedKit, diagnosticModel.unreleasedKit);
    }

    public int hashCode() {
        return (((((((((((((((((((((((((((((((((this.tid.hashCode() * 31) + this.sn.hashCode()) * 31) + this.brand.hashCode()) * 31) + this.type.hashCode()) * 31) + this.mid.hashCode()) * 31) + this.cpu.hashCode()) * 31) + this.memory.hashCode()) * 31) + this.disk.hashCode()) * 31) + this.battery.hashCode()) * 31) + this.version.hashCode()) * 31) + this.activeSession.hashCode()) * 31) + this.activeUser.hashCode()) * 31) + this.userRole.hashCode()) * 31) + this.unsyncedSale.hashCode()) * 31) + this.unsyncedTopup.hashCode()) * 31) + this.unsyncedRefund.hashCode()) * 31) + this.unsyncedCloseCashier.hashCode()) * 31) + this.unreleasedKit.hashCode();
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("DiagnosticModel(tid=");
        sb.append(this.tid).append(", sn=").append(this.sn).append(", brand=").append(this.brand).append(", type=").append(this.type).append(", mid=").append(this.mid).append(", cpu=").append(this.cpu).append(", memory=").append(this.memory).append(", disk=").append(this.disk).append(", battery=").append(this.battery).append(", version=").append(this.version).append(", activeSession=").append(this.activeSession).append(", activeUser=");
        sb.append(this.activeUser).append(", userRole=").append(this.userRole).append(", unsyncedSale=").append(this.unsyncedSale).append(", unsyncedTopup=").append(this.unsyncedTopup).append(", unsyncedRefund=").append(this.unsyncedRefund).append(", unsyncedCloseCashier=").append(this.unsyncedCloseCashier).append(", unreleasedKit=").append(this.unreleasedKit).append(')');
        return sb.toString();
    }

    public DiagnosticModel(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11, String str12, String str13, String str14, String str15, String str16, String str17, String str18) {
        Intrinsics.checkNotNullParameter(str, "tid");
        Intrinsics.checkNotNullParameter(str2, "sn");
        Intrinsics.checkNotNullParameter(str3, "brand");
        Intrinsics.checkNotNullParameter(str4, "type");
        Intrinsics.checkNotNullParameter(str5, "mid");
        Intrinsics.checkNotNullParameter(str6, "cpu");
        Intrinsics.checkNotNullParameter(str7, "memory");
        Intrinsics.checkNotNullParameter(str8, "disk");
        Intrinsics.checkNotNullParameter(str9, "battery");
        Intrinsics.checkNotNullParameter(str10, ClientCookie.VERSION_ATTR);
        Intrinsics.checkNotNullParameter(str11, "activeSession");
        Intrinsics.checkNotNullParameter(str12, "activeUser");
        Intrinsics.checkNotNullParameter(str13, "userRole");
        Intrinsics.checkNotNullParameter(str14, "unsyncedSale");
        Intrinsics.checkNotNullParameter(str15, "unsyncedTopup");
        Intrinsics.checkNotNullParameter(str16, "unsyncedRefund");
        Intrinsics.checkNotNullParameter(str17, "unsyncedCloseCashier");
        Intrinsics.checkNotNullParameter(str18, "unreleasedKit");
        this.tid = str;
        this.sn = str2;
        this.brand = str3;
        this.type = str4;
        this.mid = str5;
        this.cpu = str6;
        this.memory = str7;
        this.disk = str8;
        this.battery = str9;
        this.version = str10;
        this.activeSession = str11;
        this.activeUser = str12;
        this.userRole = str13;
        this.unsyncedSale = str14;
        this.unsyncedTopup = str15;
        this.unsyncedRefund = str16;
        this.unsyncedCloseCashier = str17;
        this.unreleasedKit = str18;
    }

    public DiagnosticModel(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, String str9, String str10, String str11, String str12, String str13, String str14, String str15, String str16, String str17, String str18, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2, (i & 4) != 0 ? "" : str3, (i & 8) != 0 ? "" : str4, (i & 16) != 0 ? "" : str5, (i & 32) != 0 ? "" : str6, (i & 64) != 0 ? "" : str7, (i & WorkQueueKt.BUFFER_CAPACITY) != 0 ? "" : str8, (i & Config.X_DENSITY) != 0 ? "" : str9, (i & 512) != 0 ? "" : str10, (i & 1024) != 0 ? "" : str11, (i & 2048) != 0 ? "" : str12, (i & ConstantsKt.DEFAULT_BLOCK_SIZE) != 0 ? "" : str13, (i & ConstantsKt.DEFAULT_BUFFER_SIZE) != 0 ? "" : str14, (i & 16384) != 0 ? "" : str15, (i & 32768) != 0 ? "" : str16, (i & 65536) != 0 ? "" : str17, (i & 131072) != 0 ? "" : str18);
    }

    public final String getTid() {
        return this.tid;
    }

    public final void setTid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.tid = str;
    }

    public final String getSn() {
        return this.sn;
    }

    public final void setSn(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.sn = str;
    }

    public final String getBrand() {
        return this.brand;
    }

    public final void setBrand(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.brand = str;
    }

    public final String getType() {
        return this.type;
    }

    public final void setType(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.type = str;
    }

    public final String getMid() {
        return this.mid;
    }

    public final void setMid(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.mid = str;
    }

    public final String getCpu() {
        return this.cpu;
    }

    public final void setCpu(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cpu = str;
    }

    public final String getMemory() {
        return this.memory;
    }

    public final void setMemory(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.memory = str;
    }

    public final String getDisk() {
        return this.disk;
    }

    public final void setDisk(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.disk = str;
    }

    public final String getBattery() {
        return this.battery;
    }

    public final void setBattery(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.battery = str;
    }

    public final String getVersion() {
        return this.version;
    }

    public final void setVersion(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.version = str;
    }

    public final String getActiveSession() {
        return this.activeSession;
    }

    public final void setActiveSession(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.activeSession = str;
    }

    public final String getActiveUser() {
        return this.activeUser;
    }

    public final void setActiveUser(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.activeUser = str;
    }

    public final String getUserRole() {
        return this.userRole;
    }

    public final void setUserRole(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.userRole = str;
    }

    public final String getUnsyncedSale() {
        return this.unsyncedSale;
    }

    public final void setUnsyncedSale(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.unsyncedSale = str;
    }

    public final String getUnsyncedTopup() {
        return this.unsyncedTopup;
    }

    public final void setUnsyncedTopup(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.unsyncedTopup = str;
    }

    public final String getUnsyncedRefund() {
        return this.unsyncedRefund;
    }

    public final void setUnsyncedRefund(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.unsyncedRefund = str;
    }

    public final String getUnsyncedCloseCashier() {
        return this.unsyncedCloseCashier;
    }

    public final void setUnsyncedCloseCashier(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.unsyncedCloseCashier = str;
    }

    public final String getUnreleasedKit() {
        return this.unreleasedKit;
    }

    public final void setUnreleasedKit(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.unreleasedKit = str;
    }
}
