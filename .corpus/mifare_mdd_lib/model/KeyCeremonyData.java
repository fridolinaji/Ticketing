package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0018\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001BA\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0005\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\u0003¢\u0006\u0002\u0010\bJ\u000b\u0010\u0015\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0016\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0017\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0018\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0019\u001a\u0004\u0018\u00010\u0003HÆ\u0003JE\u0010\u001a\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0005\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\u0003HÆ\u0001J\u0013\u0010\u001b\u001a\u00020\u001c2\b\u0010\u001d\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u001e\u001a\u00020\u001fHÖ\u0001J\t\u0010 \u001a\u00020\u0003HÖ\u0001R \u0010\u0004\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\t\u0010\n\"\u0004\b\u000b\u0010\fR \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\r\u0010\n\"\u0004\b\u000e\u0010\fR \u0010\u0005\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\n\"\u0004\b\u0010\u0010\fR \u0010\u0006\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0011\u0010\n\"\u0004\b\u0012\u0010\fR \u0010\u0007\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\n\"\u0004\b\u0014\u0010\f¨\u0006!"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/KeyCeremonyData;", "", "debugResponse", "", "createdAt", "expiredAt", "imei", "state", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V", "getCreatedAt", "()Ljava/lang/String;", "setCreatedAt", "(Ljava/lang/String;)V", "getDebugResponse", "setDebugResponse", "getExpiredAt", "setExpiredAt", "getImei", "setImei", "getState", "setState", "component1", "component2", "component3", "component4", "component5", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class KeyCeremonyData {

    @SerializedName("created_at")
    private String createdAt;

    @SerializedName("debug_response")
    private String debugResponse;

    @SerializedName("expired_at")
    private String expiredAt;

    @SerializedName("imei")
    private String imei;

    @SerializedName("state")
    private String state;

    public KeyCeremonyData() {
        this(null, null, null, null, null, 31, null);
    }

    public static KeyCeremonyData copy$default(KeyCeremonyData keyCeremonyData, String str, String str2, String str3, String str4, String str5, int i, Object obj) {
        if ((i & 1) != 0) {
            str = keyCeremonyData.debugResponse;
        }
        if ((i & 2) != 0) {
            str2 = keyCeremonyData.createdAt;
        }
        String str6 = str2;
        if ((i & 4) != 0) {
            str3 = keyCeremonyData.expiredAt;
        }
        String str7 = str3;
        if ((i & 8) != 0) {
            str4 = keyCeremonyData.imei;
        }
        String str8 = str4;
        if ((i & 16) != 0) {
            str5 = keyCeremonyData.state;
        }
        return keyCeremonyData.copy(str, str6, str7, str8, str5);
    }

    public final String getDebugResponse() {
        return this.debugResponse;
    }

    public final String getCreatedAt() {
        return this.createdAt;
    }

    public final String getExpiredAt() {
        return this.expiredAt;
    }

    public final String getImei() {
        return this.imei;
    }

    public final String getState() {
        return this.state;
    }

    public final KeyCeremonyData copy(String debugResponse, String createdAt, String expiredAt, String imei, String state) {
        return new KeyCeremonyData(debugResponse, createdAt, expiredAt, imei, state);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof KeyCeremonyData)) {
            return false;
        }
        KeyCeremonyData keyCeremonyData = (KeyCeremonyData) other;
        return Intrinsics.areEqual(this.debugResponse, keyCeremonyData.debugResponse) && Intrinsics.areEqual(this.createdAt, keyCeremonyData.createdAt) && Intrinsics.areEqual(this.expiredAt, keyCeremonyData.expiredAt) && Intrinsics.areEqual(this.imei, keyCeremonyData.imei) && Intrinsics.areEqual(this.state, keyCeremonyData.state);
    }

    public int hashCode() {
        String str = this.debugResponse;
        int iHashCode = (str == null ? 0 : str.hashCode()) * 31;
        String str2 = this.createdAt;
        int iHashCode2 = (iHashCode + (str2 == null ? 0 : str2.hashCode())) * 31;
        String str3 = this.expiredAt;
        int iHashCode3 = (iHashCode2 + (str3 == null ? 0 : str3.hashCode())) * 31;
        String str4 = this.imei;
        int iHashCode4 = (iHashCode3 + (str4 == null ? 0 : str4.hashCode())) * 31;
        String str5 = this.state;
        return iHashCode4 + (str5 != null ? str5.hashCode() : 0);
    }

    public String toString() {
        return "KeyCeremonyData(debugResponse=" + ((Object) this.debugResponse) + ", createdAt=" + ((Object) this.createdAt) + ", expiredAt=" + ((Object) this.expiredAt) + ", imei=" + ((Object) this.imei) + ", state=" + ((Object) this.state) + ')';
    }

    public KeyCeremonyData(String str, String str2, String str3, String str4, String str5) {
        this.debugResponse = str;
        this.createdAt = str2;
        this.expiredAt = str3;
        this.imei = str4;
        this.state = str5;
    }

    public KeyCeremonyData(String str, String str2, String str3, String str4, String str5, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? null : str, (i & 2) != 0 ? null : str2, (i & 4) != 0 ? null : str3, (i & 8) != 0 ? null : str4, (i & 16) != 0 ? null : str5);
    }

    public final String getDebugResponse() {
        return this.debugResponse;
    }

    public final void setDebugResponse(String str) {
        this.debugResponse = str;
    }

    public final String getCreatedAt() {
        return this.createdAt;
    }

    public final void setCreatedAt(String str) {
        this.createdAt = str;
    }

    public final String getExpiredAt() {
        return this.expiredAt;
    }

    public final void setExpiredAt(String str) {
        this.expiredAt = str;
    }

    public final String getImei() {
        return this.imei;
    }

    public final void setImei(String str) {
        this.imei = str;
    }

    public final String getState() {
        return this.state;
    }

    public final void setState(String str) {
        this.state = str;
    }
}
