package com.l0gic0l.tritomite.client;

/** Hears how a job goes. Exactly one of done and failed comes last. New methods only go to the end, with a new number. */
oneway interface IAnswer {
    /** Some more of a text that is being written. */
    void piece(String text) = 1;
    /** How far a long job is. */
    void far(long done, long total) = 2;
    void done(in Bundle result) = 3;
    void failed(String why) = 4;
}
