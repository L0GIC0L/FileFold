package com.l0gic0l.tritomite.client;

import com.l0gic0l.tritomite.client.IAnswer;

/**
 * What Tritomite does for the other apps. Apps and Tritomite are updated at different times, so nothing here ever changes its
 * meaning: new methods only go to the end, with a new number, and new kinds of work are new names of jobs.
 */
interface ITritomite {
    /** What there is, see Tritomite.State. */
    Bundle state() = 1;
    /** Begins a job, whose name and settings are in Jobs. Large data comes and goes through the two files. */
    void work(String job, in Bundle settings, in @nullable ParcelFileDescriptor input, in @nullable ParcelFileDescriptor output, IAnswer answer) = 2;
    /** Ends the job that was begun with this answer. */
    void stop(IAnswer answer) = 3;
}
