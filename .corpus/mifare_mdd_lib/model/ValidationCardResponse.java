package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000(\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0003\n\u0002\u0010\u0006\n\u0002\b\u001b\n\u0002\u0010\u000b\n\u0002\b\u0004\b\u0086\b\u0018\u00002\u00020\u0001BA\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0005\u0012\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\u0005\u0012\n\b\u0002\u0010\b\u001a\u0004\u0018\u00010\t¢\u0006\u0002\u0010\nJ\u0010\u0010\u001d\u001a\u0004\u0018\u00010\u0003HÆ\u0003¢\u0006\u0002\u0010\fJ\u000b\u0010\u001e\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u000b\u0010\u001f\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u000b\u0010 \u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u0010\u0010!\u001a\u0004\u0018\u00010\tHÆ\u0003¢\u0006\u0002\u0010\u0017JJ\u0010\"\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00052\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u00052\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\u00052\n\b\u0002\u0010\b\u001a\u0004\u0018\u00010\tHÆ\u0001¢\u0006\u0002\u0010#J\u0013\u0010$\u001a\u00020%2\b\u0010&\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010'\u001a\u00020\u0003HÖ\u0001J\t\u0010(\u001a\u00020\u0005HÖ\u0001R\"\u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u0010\n\u0002\u0010\u000f\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000eR \u0010\u0007\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0010\u0010\u0011\"\u0004\b\u0012\u0010\u0013R \u0010\u0006\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u0011\"\u0004\b\u0015\u0010\u0013R\"\u0010\b\u001a\u0004\u0018\u00010\t8\u0006@\u0006X\u0087\u000e¢\u0006\u0010\n\u0002\u0010\u001a\u001a\u0004\b\u0016\u0010\u0017\"\u0004\b\u0018\u0010\u0019R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001b\u0010\u0011\"\u0004\b\u001c\u0010\u0013¨\u0006)"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;", "", "code", "", "message", "", "ip", "hostTimestamp", "latency", "", "(Ljava/lang/Integer;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Double;)V", "getCode", "()Ljava/lang/Integer;", "setCode", "(Ljava/lang/Integer;)V", "Ljava/lang/Integer;", "getHostTimestamp", "()Ljava/lang/String;", "setHostTimestamp", "(Ljava/lang/String;)V", "getIp", "setIp", "getLatency", "()Ljava/lang/Double;", "setLatency", "(Ljava/lang/Double;)V", "Ljava/lang/Double;", "getMessage", "setMessage", "component1", "component2", "component3", "component4", "component5", "copy", "(Ljava/lang/Integer;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Double;)Lid/mdd/mifare_mdd_lib/model/ValidationCardResponse;", "equals", "", "other", "hashCode", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ValidationCardResponse {

    @SerializedName("code")
    private Integer code;

    @SerializedName("host_timestamp")
    private String hostTimestamp;

    @SerializedName("ip")
    private String ip;

    @SerializedName("latency")
    private Double latency;

    @SerializedName("message")
    private String message;

    public ValidationCardResponse() {
        this(null, null, null, null, null, 31, null);
    }

    public static ValidationCardResponse copy$default(ValidationCardResponse validationCardResponse, Integer num, String str, String str2, String str3, Double d, int i, Object obj) {
        if ((i & 1) != 0) {
            num = validationCardResponse.code;
        }
        if ((i & 2) != 0) {
            str = validationCardResponse.message;
        }
        String str4 = str;
        if ((i & 4) != 0) {
            str2 = validationCardResponse.ip;
        }
        String str5 = str2;
        if ((i & 8) != 0) {
            str3 = validationCardResponse.hostTimestamp;
        }
        String str6 = str3;
        if ((i & 16) != 0) {
            d = validationCardResponse.latency;
        }
        return validationCardResponse.copy(num, str4, str5, str6, d);
    }

    public final Integer getCode() {
        return this.code;
    }

    public final String getMessage() {
        return this.message;
    }

    public final String getIp() {
        return this.ip;
    }

    public final String getHostTimestamp() {
        return this.hostTimestamp;
    }

    public final Double getLatency() {
        return this.latency;
    }

    public final ValidationCardResponse copy(Integer code, String message, String ip, String hostTimestamp, Double latency) {
        return new ValidationCardResponse(code, message, ip, hostTimestamp, latency);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ValidationCardResponse)) {
            return false;
        }
        ValidationCardResponse validationCardResponse = (ValidationCardResponse) other;
        return Intrinsics.areEqual(this.code, validationCardResponse.code) && Intrinsics.areEqual(this.message, validationCardResponse.message) && Intrinsics.areEqual(this.ip, validationCardResponse.ip) && Intrinsics.areEqual(this.hostTimestamp, validationCardResponse.hostTimestamp) && Intrinsics.areEqual((Object) this.latency, (Object) validationCardResponse.latency);
    }

    public int hashCode() {
        Integer num = this.code;
        int iHashCode = (num == null ? 0 : num.hashCode()) * 31;
        String str = this.message;
        int iHashCode2 = (iHashCode + (str == null ? 0 : str.hashCode())) * 31;
        String str2 = this.ip;
        int iHashCode3 = (iHashCode2 + (str2 == null ? 0 : str2.hashCode())) * 31;
        String str3 = this.hostTimestamp;
        int iHashCode4 = (iHashCode3 + (str3 == null ? 0 : str3.hashCode())) * 31;
        Double d = this.latency;
        return iHashCode4 + (d != null ? d.hashCode() : 0);
    }

    public String toString() {
        return "ValidationCardResponse(code=" + this.code + ", message=" + ((Object) this.message) + ", ip=" + ((Object) this.ip) + ", hostTimestamp=" + ((Object) this.hostTimestamp) + ", latency=" + this.latency + ')';
    }

    public ValidationCardResponse(Integer num, String str, String str2, String str3, Double d) {
        this.code = num;
        this.message = str;
        this.ip = str2;
        this.hostTimestamp = str3;
        this.latency = d;
    }

    public ValidationCardResponse(Integer num, String str, String str2, String str3, Double d, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? null : num, (i & 2) != 0 ? null : str, (i & 4) != 0 ? null : str2, (i & 8) != 0 ? null : str3, (i & 16) != 0 ? null : d);
    }

    public final Integer getCode() {
        return this.code;
    }

    public final void setCode(Integer num) {
        this.code = num;
    }

    public final String getMessage() {
        return this.message;
    }

    public final void setMessage(String str) {
        this.message = str;
    }

    public final String getIp() {
        return this.ip;
    }

    public final void setIp(String str) {
        this.ip = str;
    }

    public final String getHostTimestamp() {
        return this.hostTimestamp;
    }

    public final void setHostTimestamp(String str) {
        this.hostTimestamp = str;
    }

    public final Double getLatency() {
        return this.latency;
    }

    public final void setLatency(Double d) {
        this.latency = d;
    }
}
