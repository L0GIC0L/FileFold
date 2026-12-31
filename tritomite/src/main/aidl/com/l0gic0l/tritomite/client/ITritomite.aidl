/*
 * This file is auto-generated.  DO NOT MODIFY.
 * Using: /root/sdk/build-tools/37.0.0/aidl -I/home/user/FileFold/tritomite/src/main/aidl -p/root/sdk/platforms/android-37.0/framework.aidl -ogen /home/user/FileFold/tritomite/src/main/aidl/com/l0gic0l/tritomite/client/IAnswer.aidl /home/user/FileFold/tritomite/src/main/aidl/com/l0gic0l/tritomite/client/ITritomite.aidl
 *
 * DO NOT CHECK THIS FILE INTO A CODE TREE (e.g. git, etc..).
 * ALWAYS GENERATE THIS FILE FROM UPDATED AIDL COMPILER
 * AS A BUILD INTERMEDIATE ONLY. THIS IS NOT SOURCE CODE.
 */
package com.l0gic0l.tritomite.client;
/** Hears how a job goes. Exactly one of done and failed comes last. New methods only go to the end, with a new number. */
public interface IAnswer extends android.os.IInterface
{
  /** Default implementation for IAnswer. */
  public static class Default implements com.l0gic0l.tritomite.client.IAnswer
  {
    /** Some more of a text that is being written. */
    @Override public void piece(java.lang.String text) throws android.os.RemoteException
    {
    }
    /** How far a long job is. */
    @Override public void far(long done, long total) throws android.os.RemoteException
    {
    }
    @Override public void done(android.os.Bundle result) throws android.os.RemoteException
    {
    }
    @Override public void failed(java.lang.String why) throws android.os.RemoteException
    {
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements com.l0gic0l.tritomite.client.IAnswer
  {
    /** Construct the stub and attach it to the interface. */
    @SuppressWarnings("this-escape")
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an com.l0gic0l.tritomite.client.IAnswer interface,
     * generating a proxy if needed.
     */
    public static com.l0gic0l.tritomite.client.IAnswer asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof com.l0gic0l.tritomite.client.IAnswer))) {
        return ((com.l0gic0l.tritomite.client.IAnswer)iin);
      }
      return new com.l0gic0l.tritomite.client.IAnswer.Stub.Proxy(obj);
    }
    @Override public android.os.IBinder asBinder()
    {
      return this;
    }
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException
    {
      if (code >= android.os.IBinder.FIRST_CALL_TRANSACTION && code <= android.os.IBinder.LAST_CALL_TRANSACTION) {
        data.enforceInterface(DESCRIPTOR);
      }
      switch (code)
      {
        case TRANSACTION_piece:
        {
          java.lang.String _arg0;
          _arg0 = data.readString();
          this.piece(_arg0);
          break;
        }
        case TRANSACTION_far:
        {
          long _arg0;
          _arg0 = data.readLong();
          long _arg1;
          _arg1 = data.readLong();
          this.far(_arg0, _arg1);
          break;
        }
        case TRANSACTION_done:
        {
          android.os.Bundle _arg0;
          _arg0 = _Parcel.readTypedObject(data, android.os.Bundle.CREATOR);
          this.done(_arg0);
          break;
        }
        case TRANSACTION_failed:
        {
          java.lang.String _arg0;
          _arg0 = data.readString();
          this.failed(_arg0);
          break;
        }
        default:
        {
          return super.onTransact(code, data, reply, flags);
        }
      }
      return true;
    }
    private static final class Proxy implements com.l0gic0l.tritomite.client.IAnswer
    {
      private android.os.IBinder mRemote;
      Proxy(android.os.IBinder remote)
      {
        mRemote = remote;
      }
      @Override public android.os.IBinder asBinder()
      {
        return mRemote;
      }
      public final java.lang.String getInterfaceDescriptor()
      {
        return DESCRIPTOR;
      }
      /** Some more of a text that is being written. */
      @Override public void piece(java.lang.String text) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeString(text);
          boolean _status = mRemote.transact(Stub.TRANSACTION_piece, _data, null, android.os.IBinder.FLAG_ONEWAY);
        }
        finally {
          _data.recycle();
        }
      }
      /** How far a long job is. */
      @Override public void far(long done, long total) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeLong(done);
          _data.writeLong(total);
          boolean _status = mRemote.transact(Stub.TRANSACTION_far, _data, null, android.os.IBinder.FLAG_ONEWAY);
        }
        finally {
          _data.recycle();
        }
      }
      @Override public void done(android.os.Bundle result) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _Parcel.writeTypedObject(_data, result, 0);
          boolean _status = mRemote.transact(Stub.TRANSACTION_done, _data, null, android.os.IBinder.FLAG_ONEWAY);
        }
        finally {
          _data.recycle();
        }
      }
      @Override public void failed(java.lang.String why) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeString(why);
          boolean _status = mRemote.transact(Stub.TRANSACTION_failed, _data, null, android.os.IBinder.FLAG_ONEWAY);
        }
        finally {
          _data.recycle();
        }
      }
    }
    static final int TRANSACTION_piece = (android.os.IBinder.FIRST_CALL_TRANSACTION + 1);
    static final int TRANSACTION_far = (android.os.IBinder.FIRST_CALL_TRANSACTION + 2);
    static final int TRANSACTION_done = (android.os.IBinder.FIRST_CALL_TRANSACTION + 3);
    static final int TRANSACTION_failed = (android.os.IBinder.FIRST_CALL_TRANSACTION + 4);
  }
  /** @hide */
  public static final java.lang.String DESCRIPTOR = "com.l0gic0l.tritomite.client.IAnswer";
  /** Some more of a text that is being written. */
  public void piece(java.lang.String text) throws android.os.RemoteException;
  /** How far a long job is. */
  public void far(long done, long total) throws android.os.RemoteException;
  public void done(android.os.Bundle result) throws android.os.RemoteException;
  public void failed(java.lang.String why) throws android.os.RemoteException;
  /** @hide */
  static class _Parcel {
    static private <T> T readTypedObject(
        android.os.Parcel parcel,
        android.os.Parcelable.Creator<T> c) {
      if (parcel.readInt() != 0) {
          return c.createFromParcel(parcel);
      } else {
          return null;
      }
    }
    static private <T extends android.os.Parcelable> void writeTypedObject(
        android.os.Parcel parcel, T value, int parcelableFlags) {
      if (value != null) {
        parcel.writeInt(1);
        value.writeToParcel(parcel, parcelableFlags);
      } else {
        parcel.writeInt(0);
      }
    }
  }
}
