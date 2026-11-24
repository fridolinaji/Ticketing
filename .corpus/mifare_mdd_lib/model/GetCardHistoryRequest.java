package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000\"\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\u000e\n\u0002\b\f\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0002\b\u0002\b\u0086\b\u0018\u00002\u00020\u0001B\u0019\u0012\b\b\u0002\u0010\u0002\u001a\u00020\u0003\u0012\b\b\u0002\u0010\u0004\u001a\u00020\u0003¢\u0006\u0002\u0010\u0005J\t\u0010\f\u001a\u00020\u0003HÆ\u0003J\t\u0010\r\u001a\u00020\u0003HÆ\u0003J\u001d\u0010\u000e\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u0003HÆ\u0001J\u0013\u0010\u000f\u001a\u00020\u00102\b\u0010\u0011\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0012\u001a\u00020\u0013HÖ\u0001J\t\u0010\u0014\u001a\u00020\u0003HÖ\u0001R\u001e\u0010\u0002\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0006\u0010\u0007\"\u0004\b\b\u0010\tR\u001e\u0010\u0004\u001a\u00020\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\n\u0010\u0007\"\u0004\b\u000b\u0010\t¨\u0006\u0015"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/GetCardHistoryRequest;", "", "cardNumber", "", "limit", "(Ljava/lang/String;Ljava/lang/String;)V", "getCardNumber", "()Ljava/lang/String;", "setCardNumber", "(Ljava/lang/String;)V", "getLimit", "setLimit", "component1", "component2", "copy", "equals", "", "other", "hashCode", "", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class GetCardHistoryRequest {

    @SerializedName("card_number")
    private String cardNumber;

    @SerializedName("limit")
    private String limit;

    public GetCardHistoryRequest() {
        this(null, 0 == true ? 1 : 0, 3, 0 == true ? 1 : 0);
    }

    public static GetCardHistoryRequest copy$default(GetCardHistoryRequest getCardHistoryRequest, String str, String str2, int i, Object obj) {
        if ((i & 1) != 0) {
            str = getCardHistoryRequest.cardNumber;
        }
        if ((i & 2) != 0) {
            str2 = getCardHistoryRequest.limit;
        }
        return getCardHistoryRequest.copy(str, str2);
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final String getLimit() {
        return this.limit;
    }

    public final GetCardHistoryRequest copy(String cardNumber, String limit) {
        Intrinsics.checkNotNullParameter(cardNumber, "cardNumber");
        Intrinsics.checkNotNullParameter(limit, "limit");
        return new GetCardHistoryRequest(cardNumber, limit);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof GetCardHistoryRequest)) {
            return false;
        }
        GetCardHistoryRequest getCardHistoryRequest = (GetCardHistoryRequest) other;
        return Intrinsics.areEqual(this.cardNumber, getCardHistoryRequest.cardNumber) && Intrinsics.areEqual(this.limit, getCardHistoryRequest.limit);
    }

    public int hashCode() {
        return (this.cardNumber.hashCode() * 31) + this.limit.hashCode();
    }

    public String toString() {
        return "GetCardHistoryRequest(cardNumber=" + this.cardNumber + ", limit=" + this.limit + ')';
    }

    public GetCardHistoryRequest(String str, String str2) {
        Intrinsics.checkNotNullParameter(str, "cardNumber");
        Intrinsics.checkNotNullParameter(str2, "limit");
        this.cardNumber = str;
        this.limit = str2;
    }

    public GetCardHistoryRequest(String str, String str2, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? "" : str, (i & 2) != 0 ? "" : str2);
    }

    public final String getCardNumber() {
        return this.cardNumber;
    }

    public final void setCardNumber(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.cardNumber = str;
    }

    public final String getLimit() {
        return this.limit;
    }

    public final void setLimit(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.limit = str;
    }
}
