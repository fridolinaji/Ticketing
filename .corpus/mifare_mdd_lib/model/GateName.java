package id.mdd.mifare_mdd_lib.model;

import kotlin.Metadata;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000 \n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0002\b\r\n\u0002\u0010\u000b\n\u0002\b\u0004\b\u0086\b\u0018\u00002\u00020\u0001B\u0015\u0012\u0006\u0010\u0002\u001a\u00020\u0003\u0012\u0006\u0010\u0004\u001a\u00020\u0005¢\u0006\u0002\u0010\u0006J\t\u0010\u000f\u001a\u00020\u0003HÆ\u0003J\t\u0010\u0010\u001a\u00020\u0005HÆ\u0003J\u001d\u0010\u0011\u001a\u00020\u00002\b\b\u0002\u0010\u0002\u001a\u00020\u00032\b\b\u0002\u0010\u0004\u001a\u00020\u0005HÆ\u0001J\u0013\u0010\u0012\u001a\u00020\u00132\b\u0010\u0014\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u0015\u001a\u00020\u0003HÖ\u0001J\t\u0010\u0016\u001a\u00020\u0005HÖ\u0001R\u001a\u0010\u0002\u001a\u00020\u0003X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\nR\u001a\u0010\u0004\u001a\u00020\u0005X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000e¨\u0006\u0017"}, d2 = {"Lid/mdd/mifare_mdd_lib/model/GateName;", "", "kodeGate", "", "nameGate", "", "(ILjava/lang/String;)V", "getKodeGate", "()I", "setKodeGate", "(I)V", "getNameGate", "()Ljava/lang/String;", "setNameGate", "(Ljava/lang/String;)V", "component1", "component2", "copy", "equals", "", "other", "hashCode", "toString", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class GateName {
    private int kodeGate;
    private String nameGate;

    public static GateName copy$default(GateName gateName, int i, String str, int i2, Object obj) {
        if ((i2 & 1) != 0) {
            i = gateName.kodeGate;
        }
        if ((i2 & 2) != 0) {
            str = gateName.nameGate;
        }
        return gateName.copy(i, str);
    }

    public final int getKodeGate() {
        return this.kodeGate;
    }

    public final String getNameGate() {
        return this.nameGate;
    }

    public final GateName copy(int kodeGate, String nameGate) {
        Intrinsics.checkNotNullParameter(nameGate, "nameGate");
        return new GateName(kodeGate, nameGate);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof GateName)) {
            return false;
        }
        GateName gateName = (GateName) other;
        return this.kodeGate == gateName.kodeGate && Intrinsics.areEqual(this.nameGate, gateName.nameGate);
    }

    public int hashCode() {
        return (Integer.hashCode(this.kodeGate) * 31) + this.nameGate.hashCode();
    }

    public String toString() {
        return "GateName(kodeGate=" + this.kodeGate + ", nameGate=" + this.nameGate + ')';
    }

    public GateName(int i, String str) {
        Intrinsics.checkNotNullParameter(str, "nameGate");
        this.kodeGate = i;
        this.nameGate = str;
    }

    public final int getKodeGate() {
        return this.kodeGate;
    }

    public final String getNameGate() {
        return this.nameGate;
    }

    public final void setKodeGate(int i) {
        this.kodeGate = i;
    }

    public final void setNameGate(String str) {
        Intrinsics.checkNotNullParameter(str, "<set-?>");
        this.nameGate = str;
    }
}
