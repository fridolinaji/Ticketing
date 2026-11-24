package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000(\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0002\b\u0002\n\u0002\u0010\u0006\n\u0002\b\u0018\n\u0002\u0010\u000b\n\u0002\b\u0004\b\u0086\b\u0018\u00002\u00020\u0001B5\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005\u0012\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u0005\u0012\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\b¢\u0006\u0002\u0010\tJ\u0010\u0010\u001a\u001a\u0004\u0018\u00010\u0003HÆ\u0003¢\u0006\u0002\u0010\u000bJ\u000b\u0010\u001b\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u000b\u0010\u001c\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u0010\u0010\u001d\u001a\u0004\u0018\u00010\bHÆ\u0003¢\u0006\u0002\u0010\u0014J>\u0010\u001e\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00052\n\b\u0002\u0010\u0006\u001a\u0004\u0018\u00010\u00052\n\b\u0002\u0010\u0007\u001a\u0004\u0018\u00010\bHÆ\u0001¢\u0006\u0002\u0010\u001fJ\u0013\u0010 \u001a\u00020!2\b\u0010\"\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010#\u001a\u00020\u0003HÖ\u0001J\t\u0010$\u001a\u00020\u0005HÖ\u0001R\"\u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u0010\n\u0002\u0010\u000e\u001a\u0004\b\n\u0010\u000b\"\u0004\b\f\u0010\rR \u0010\u0006\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R\"\u0010\u0007\u001a\u0004\u0018\u00010\b8\u0006@\u0006X\u0087\u000e¢\u0006\u0010\n\u0002\u0010\u0017\u001a\u0004\b\u0013\u0010\u0014\"\u0004\b\u0015\u0010\u0016R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0018\u0010\u0010\"\u0004\b\u0019\u0010\u0012¨\u0006%"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;", "", "code", "", "message", "", "hostTimestamp", "latency", "", "(Ljava/lang/Integer;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Double;)V", "getCode", "()Ljava/lang/Integer;", "setCode", "(Ljava/lang/Integer;)V", "Ljava/lang/Integer;", "getHostTimestamp", "()Ljava/lang/String;", "setHostTimestamp", "(Ljava/lang/String;)V", "getLatency", "()Ljava/lang/Double;", "setLatency", "(Ljava/lang/Double;)V", "Ljava/lang/Double;", "getMessage", "setMessage", "component1", "component2", "component3", "component4", "copy", "(Ljava/lang/Integer;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Double;)Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;", "equals", "", "other", "hashCode", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class ResponseRefundPrepaid {

    @SerializedName("code")
    private Integer code;

    @SerializedName("host_timestamp")
    private String hostTimestamp;

    @SerializedName("latency")
    private Double latency;

    @SerializedName("message")
    private String message;

    public ResponseRefundPrepaid() {
        this(null, null, null, null, 15, null);
    }

    public static ResponseRefundPrepaid copy$default(ResponseRefundPrepaid responseRefundPrepaid, Integer num, String str, String str2, Double d, int i, Object obj) {
        if ((i & 1) != 0) {
            num = responseRefundPrepaid.code;
        }
        if ((i & 2) != 0) {
            str = responseRefundPrepaid.message;
        }
        if ((i & 4) != 0) {
            str2 = responseRefundPrepaid.hostTimestamp;
        }
        if ((i & 8) != 0) {
            d = responseRefundPrepaid.latency;
        }
        return responseRefundPrepaid.copy(num, str, str2, d);
    }

    public final Integer getCode() {
        return this.code;
    }

    public final String getMessage() {
        return this.message;
    }

    public final String getHostTimestamp() {
        return this.hostTimestamp;
    }

    public final Double getLatency() {
        return this.latency;
    }

    public final ResponseRefundPrepaid copy(Integer code, String message, String hostTimestamp, Double latency) {
        return new ResponseRefundPrepaid(code, message, hostTimestamp, latency);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ResponseRefundPrepaid)) {
            return false;
        }
        ResponseRefundPrepaid responseRefundPrepaid = (ResponseRefundPrepaid) other;
        return Intrinsics.areEqual(this.code, responseRefundPrepaid.code) && Intrinsics.areEqual(this.message, responseRefundPrepaid.message) && Intrinsics.areEqual(this.hostTimestamp, responseRefundPrepaid.hostTimestamp) && Intrinsics.areEqual((Object) this.latency, (Object) responseRefundPrepaid.latency);
    }

    public int hashCode() {
        Integer num = this.code;
        int iHashCode = (num == null ? 0 : num.hashCode()) * 31;
        String str = this.message;
        int iHashCode2 = (iHashCode + (str == null ? 0 : str.hashCode())) * 31;
        String str2 = this.hostTimestamp;
        int iHashCode3 = (iHashCode2 + (str2 == null ? 0 : str2.hashCode())) * 31;
        Double d = this.latency;
        return iHashCode3 + (d != null ? d.hashCode() : 0);
    }

    public String toString() {
        return "ResponseRefundPrepaid(code=" + this.code + ", message=" + ((Object) this.message) + ", hostTimestamp=" + ((Object) this.hostTimestamp) + ", latency=" + this.latency + ')';
    }

    public ResponseRefundPrepaid(Integer num, String str, String str2, Double d) {
        this.code = num;
        this.message = str;
        this.hostTimestamp = str2;
        this.latency = d;
    }

    public ResponseRefundPrepaid(Integer num, String str, String str2, Double d, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? 0 : num, (i & 2) != 0 ? "" : str, (i & 4) != 0 ? "" : str2, (i & 8) != 0 ? Double.valueOf(0.0d) : d);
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
