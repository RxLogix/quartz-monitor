package grails.plugins.quartz

import grails.testing.web.controllers.ControllerUnitTest
import org.quartz.CronTrigger
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.Trigger
import org.quartz.TriggerKey
import org.quartz.impl.triggers.CronTriggerImpl
import spock.lang.Specification

class QuartzControllerSpec extends Specification implements ControllerUnitTest<QuartzController> {

    Scheduler scheduler

    def setup() {
        scheduler = Mock(Scheduler)
        controller.quartzScheduler = scheduler
    }

    def cleanup() {
        // Both maps are static — clear them so state does not leak between features
        QuartzController.triggers.clear()
        QuartzMonitorJobFactory.jobRuns.clear()
    }

    void "index redirects to list"() {
        when:
        controller.index()

        then:
        response.redirectedUrl == '/quartz/list'
    }

    void "list builds a model row per job trigger with its state"() {
        given:
        JobKey jobKey = new JobKey('job1', 'group1')
        TriggerKey triggerKey = new TriggerKey('trigger1', 'group1')
        Trigger trigger = Mock(Trigger) {
            getKey() >> triggerKey
        }

        when:
        def model = controller.list()

        then:
        1 * scheduler.getJobGroupNames() >> ['group1']
        1 * scheduler.getJobKeys(_) >> ([jobKey] as Set)
        1 * scheduler.getTriggersOfJob(jobKey) >> [trigger]
        1 * scheduler.getTriggerState(triggerKey) >> Trigger.TriggerState.NORMAL
        1 * scheduler.isInStandbyMode() >> false

        and:
        model.jobs.size() == 1
        model.jobs[0].group == 'group1'
        model.jobs[0].name == 'job1'
        model.jobs[0].trigger == trigger
        model.jobs[0].triggerStatus == Trigger.TriggerState.NORMAL
        model.schedulerInStandbyMode == false
        model.now instanceof Date
    }

    void "list emits a row without a trigger for a job that has none"() {
        given:
        JobKey jobKey = new JobKey('job2', 'group1')

        when:
        def model = controller.list()

        then:
        1 * scheduler.getJobGroupNames() >> ['group1']
        1 * scheduler.getJobKeys(_) >> ([jobKey] as Set)
        1 * scheduler.getTriggersOfJob(jobKey) >> []
        1 * scheduler.isInStandbyMode() >> false
        0 * scheduler.getTriggerState(_)

        and:
        model.jobs.size() == 1
        model.jobs[0].name == 'job2'
        !model.jobs[0].containsKey('trigger')
    }

    void "stop unschedules the trigger and stashes it when the key is found"() {
        given:
        params.triggerGroup = 'group1'
        params.triggerName = 'trigger1'
        params.jobName = 'job1'
        TriggerKey key = new TriggerKey('trigger1', 'group1')
        Trigger trigger = Mock(Trigger)

        when:
        controller.stop()

        then:
        1 * scheduler.getTriggerKeys(_) >> ([key] as Set)
        1 * scheduler.getTrigger(key) >> trigger
        1 * scheduler.unscheduleJob(key)

        and:
        QuartzController.triggers['job1'] == trigger
        response.redirectedUrl == '/quartz/list'
    }

    void "stop sets a flash message when no trigger key matches"() {
        given:
        params.triggerGroup = 'group1'
        params.triggerName = 'missing'
        params.jobName = 'job1'

        when:
        controller.stop()

        then:
        1 * scheduler.getTriggerKeys(_) >> ([] as Set)
        0 * scheduler.unscheduleJob(_)

        and:
        flash.message?.contains('No trigger key could be found')
        response.redirectedUrl == '/quartz/list'
    }

    void "start reschedules a previously stopped trigger"() {
        given:
        params.jobName = 'job1'
        Trigger trigger = Mock(Trigger)
        QuartzController.triggers['job1'] = trigger

        when:
        controller.start()

        then:
        1 * scheduler.scheduleJob(trigger)
        response.redirectedUrl == '/quartz/list'
    }

    void "start sets a flash message when there is no stored trigger"() {
        given:
        params.jobName = 'unknown'

        when:
        controller.start()

        then:
        0 * scheduler.scheduleJob(_)
        flash.message?.contains('No trigger could be found')
        response.redirectedUrl == '/quartz/list'
    }

    void "pause pauses the job when the key is found"() {
        given:
        params.jobGroup = 'group1'
        params.jobName = 'job1'
        JobKey key = new JobKey('job1', 'group1')

        when:
        controller.pause()

        then:
        1 * scheduler.getJobKeys(_) >> ([key] as Set)
        1 * scheduler.pauseJob(key)
        response.redirectedUrl == '/quartz/list'
    }

    void "resume resumes the job when the key is found"() {
        given:
        params.jobGroup = 'group1'
        params.jobName = 'job1'
        JobKey key = new JobKey('job1', 'group1')

        when:
        controller.resume()

        then:
        1 * scheduler.getJobKeys(_) >> ([key] as Set)
        1 * scheduler.resumeJob(key)
        response.redirectedUrl == '/quartz/list'
    }

    void "runNow triggers the job when the key is found"() {
        given:
        params.jobGroup = 'group1'
        params.jobName = 'job1'
        JobKey key = new JobKey('job1', 'group1')

        when:
        controller.runNow()

        then:
        1 * scheduler.getJobKeys(_) >> ([key] as Set)
        1 * scheduler.triggerJob(key)
        response.redirectedUrl == '/quartz/list'
    }

    void "runNow sets a flash message when the job key is missing"() {
        given:
        params.jobGroup = 'group1'
        params.jobName = 'missing'

        when:
        controller.runNow()

        then:
        1 * scheduler.getJobKeys(_) >> ([] as Set)
        0 * scheduler.triggerJob(_)
        flash.message?.contains('No job key could be found')
        response.redirectedUrl == '/quartz/list'
    }

    void "startScheduler starts the scheduler"() {
        when:
        controller.startScheduler()

        then:
        1 * scheduler.start()
        response.redirectedUrl == '/quartz/list'
    }

    void "stopScheduler puts the scheduler in standby"() {
        when:
        controller.stopScheduler()

        then:
        1 * scheduler.standby()
        response.redirectedUrl == '/quartz/list'
    }

    void "editCronTrigger returns the trigger model for a cron trigger"() {
        given:
        params.triggerName = 't1'
        params.triggerGroup = 'group1'
        CronTrigger trigger = Mock(CronTrigger)

        when:
        def model = controller.editCronTrigger()

        then:
        1 * scheduler.getTrigger(_) >> trigger
        model.trigger == trigger
    }

    void "editCronTrigger redirects with a flash message when the trigger is not a cron trigger"() {
        given:
        params.triggerName = 't1'
        params.triggerGroup = 'group1'
        Trigger trigger = Mock(Trigger)

        when:
        controller.editCronTrigger()

        then:
        1 * scheduler.getTrigger(_) >> trigger
        flash.message?.contains('not a cron trigger')
        response.redirectedUrl == '/quartz/list'
    }

    void "saveCronTrigger reschedules the trigger with the new expression"() {
        given:
        params.triggerName = 't1'
        params.triggerGroup = 'group1'
        params.cronexpression = '0 0 12 * * ?'
        // Real trigger: the controller casts `getTrigger(...) as CronTrigger`, and Groovy's `as`
        // coercion resolves to null against a Spock mock — so use a concrete CronTriggerImpl.
        CronTriggerImpl trigger = new CronTriggerImpl(name: 't1', group: 'group1')

        when:
        controller.saveCronTrigger()

        then:
        1 * scheduler.getTrigger(_) >> trigger
        1 * scheduler.rescheduleJob(_, trigger)

        and:
        trigger.cronExpression == '0 0 12 * * ?'
        response.redirectedUrl == '/quartz/list'
    }

    void "saveCronTrigger redirects with a flash message when params are missing"() {
        given:
        params.triggerName = ''
        params.cronexpression = '0 0 12 * * ?'

        when:
        controller.saveCronTrigger()

        then:
        0 * scheduler.getTrigger(_)
        flash.message?.contains('Invalid trigger parameters')
        response.redirectedUrl == '/quartz/list'
    }

    void "saveCronTrigger re-renders the edit view with a flash message on a bad expression"() {
        given:
        params.triggerName = 't1'
        params.triggerGroup = 'group1'
        params.cronexpression = 'not-a-cron'
        // Real CronTriggerImpl.setCronExpression does the parsing and throws on an invalid expression
        CronTriggerImpl trigger = new CronTriggerImpl(name: 't1', group: 'group1')

        when:
        controller.saveCronTrigger()

        then:
        1 * scheduler.getTrigger(_) >> trigger
        0 * scheduler.rescheduleJob(_, _)
        flash.message?.contains('was not correct')
        view?.endsWith('editCronTrigger')
    }
}
