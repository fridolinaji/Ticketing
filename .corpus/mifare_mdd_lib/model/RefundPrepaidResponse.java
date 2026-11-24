package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000:\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\b\u0012\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B7\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005\u0012\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t¢\u0006\u0002\u0010\nJ\u000b\u0010\u0017\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0018\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u0019\u0010\u0019\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0003J;\u0010\u001a\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00052\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0001J\u0013\u0010\u001b\u001a\u00020\u001c2\b\u0010\u001d\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u001e\u001a\u00020\u001fHÖ\u0001J\t\u0010 \u001a\u00020!HÖ\u0001R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000eR.\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t8\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0014\"\u0004\b\u0015\u0010\u0016¨\u0006\""}, d2 = {"Lid/mdd/mifare_mdd_lib/model/RefundPrepaidResponse;", "", "response", "Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;", "data", "Lid/mdd/mifare_mdd_lib/model/DataRefundPrepaid;", "errors", "Ljava/util/ArrayList;", "Lid/mdd/mifare_mdd_lib/model/ErrorsRefundPrepaid;", "Lkotlin/collections/ArrayList;", "(Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;Lid/mdd/mifare_mdd_lib/model/DataRefundPrepaid;Ljava/util/ArrayList;)V", "getData", "()Lid/mdd/mifare_mdd_lib/model/DataRefundPrepaid;", "setData", "(Lid/mdd/mifare_mdd_lib/model/DataRefundPrepaid;)V", "getErrors", "()Ljava/util/ArrayList;", "setErrors", "(Ljava/util/ArrayList;)V", "getResponse", "()Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;", "setResponse", "(Lid/mdd/mifare_mdd_lib/model/ResponseRefundPrepaid;)V", "component1", "component2", "component3", "copy", "equals", "", "other", "hashCode", "", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class RefundPrepaidResponse {

    @SerializedName("data")
    private DataRefundPrepaid data;

    @SerializedName("errors")
    private ArrayList<ErrorsRefundPrepaid> errors;

    @SerializedName("response")
    private ResponseRefundPrepaid response;

    public RefundPrepaidResponse() {
        this(null, null, null, 7, null);
    }

    public static RefundPrepaidResponse copy$default(RefundPrepaidResponse refundPrepaidResponse, ResponseRefundPrepaid responseRefundPrepaid, DataRefundPrepaid dataRefundPrepaid, ArrayList arrayList, int i, Object obj) {
        if ((i & 1) != 0) {
            responseRefundPrepaid = refundPrepaidResponse.response;
        }
        if ((i & 2) != 0) {
            dataRefundPrepaid = refundPrepaidResponse.data;
        }
        if ((i & 4) != 0) {
            arrayList = refundPrepaidResponse.errors;
        }
        return refundPrepaidResponse.copy(responseRefundPrepaid, dataRefundPrepaid, arrayList);
    }

    public final ResponseRefundPrepaid getResponse() {
        return this.response;
    }

    public final DataRefundPrepaid getData() {
        return this.data;
    }

    public final ArrayList<ErrorsRefundPrepaid> component3() {
        return this.errors;
    }

    public final RefundPrepaidResponse copy(ResponseRefundPrepaid response, DataRefundPrepaid data, ArrayList<ErrorsRefundPrepaid> errors) {
        Intrinsics.checkNotNullParameter(errors, "errors");
        return new RefundPrepaidResponse(response, data, errors);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RefundPrepaidResponse)) {
            return false;
        }
        RefundPrepaidResponse refundPrepaidResponse = (RefundPrepaidResponse) other;
        return Intrinsics.areEqual(this.response, refundPrepaidResponse.response) && Intrinsics.areEqual(this.data, refundPrepaidResponse.data) && Intrinsics.areEqual(this.errors, refundPrepaidResponse.errors);
    }

    public int hashCode() {
        ResponseRefundPrepaid responseRefundPrepaid = this.response;
        int iHashCode = (responseRefundPrepaid == null ? 0 : responseRefundPrepaid.hashCode()) * 31;
        DataRefundPrepaid dataRefundPrepaid = this.data;
        return ((iHashCode + (dataRefundPrepaid != null ? dataRefundPrepaid.hashCode() : 0)) * 31) + this.errors.hashCode();
    }

    public String toString() {
        return "RefundPrepaidResponse(response=" + this.response + ", data=" + this.data + ", errors=" + this.errors + ')';
    }

    public RefundPrepaidResponse(ResponseRefundPrepaid responseRefundPrepaid, DataRefundPrepaid dataRefundPrepaid, ArrayList<ErrorsRefundPrepaid> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "errors");
        this.response = responseRefundPrepaid;
        this.data = dataRefundPrepaid;
        this.errors = arrayList;
    }

    public RefundPrepaidResponse(ResponseRefundPrepaid responseRefundPrepaid, DataRefundPrepaid dataRefundPrepaid, ArrayList arrayList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ResponseRefundPrepaid(null, null, null, null, 15, null) : responseRefundPrepaid, (i & 2) != 0 ? new DataRefundPrepaid(null, 1, null) : dataRefundPrepaid, (i & 4) != 0 ? new ArrayList() : arrayList);
    }

    public final ResponseRefundPrepaid getResponse() {
        return this.response;
    }

    public final void setResponse(ResponseRefundPrepaid responseRefundPrepaid) {
        this.response = responseRefundPrepaid;
    }

    public final DataRefundPrepaid getData() {
        return this.data;
    }

    public final void setData(DataRefundPrepaid dataRefundPrepaid) {
        this.data = dataRefundPrepaid;
    }

    public final ArrayList<ErrorsRefundPrepaid> getErrors() {
        return this.errors;
    }

    public final void setErrors(ArrayList<ErrorsRefundPrepaid> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.errors = arrayList;
    }
}
